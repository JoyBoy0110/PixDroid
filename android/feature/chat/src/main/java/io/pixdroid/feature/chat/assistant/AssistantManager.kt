package io.pixdroid.feature.chat.assistant

import io.pixdroid.feature.chat.voice.shouldRetryListening
import io.pixdroid.feature.chat.component.speakable
import android.content.ContentResolver
import android.speech.SpeechRecognizer
import android.util.Base64
import android.util.Log
import androidx.core.net.toUri
import io.pixdroid.core.domain.model.AssistantMessage
import io.pixdroid.core.domain.model.VoicePhase
import io.pixdroid.core.domain.repository.AssistantConnection
import io.pixdroid.feature.chat.voice.CameraCaptureManager
import io.pixdroid.feature.chat.voice.ScreenCaptureManager
import io.pixdroid.feature.chat.voice.SpeechRecognizerWrapper
import io.pixdroid.feature.chat.voice.SttResult
import io.pixdroid.feature.chat.voice.TextToSpeechWrapper
import io.pixdroid.feature.chat.voice.ChatTurn
import io.pixdroid.feature.chat.voice.VoiceModeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantManager(
    private val sttWrapper: SpeechRecognizerWrapper,
    private val ttsWrapper: TextToSpeechWrapper,
    private val connection: AssistantConnection,
    private val cameraCaptureManager: CameraCaptureManager,
    private val screenCaptureManager: ScreenCaptureManager,
    private val contentResolver: ContentResolver
) {

    private val _state = MutableStateFlow(VoiceModeState())
    val state: StateFlow<VoiceModeState> = _state.asStateFlow()

    private val _isPaused = MutableStateFlow(false)

    /** Called for commands the phone handles itself (see [LocalCommands]); return true when it was handled. */
    var onLocalCommand: ((LocalCommands.Command) -> Boolean)? = null

    /** true: the mic opens again after every answer (pixel character). false: only when asked (chat panel). */
    var keepListening: Boolean = true

    /** With [keepListening] off: listen once as soon as the assistant opens (it was opened by voice or the side key). */
    var listenOnOpen: Boolean = true

    /** "voice" speaks replies only after the user spoke, "always" or "never". */
    var speakMode: String = "voice"

    /** Input mode sent with each message: "assistant" asks for short spoken answers, "text" for full written ones. */
    var replyMode: String = "assistant"

    /** Longest stretch of a reply that is read aloud (the whole reply is always shown). */
    var speechLimit: Int = Int.MAX_VALUE

    private val typedChannel = Channel<String>(Channel.UNLIMITED)
    private val micRequests = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var armed = true

    /** Sends something the user typed. A reply to typed text is not read aloud unless [speakMode] is "always". */
    fun submitText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (_state.value.phase == VoicePhase.SPEAKING) ttsWrapper.stop()
        typedChannel.trySend(t)
    }

    /** Opens the mic once (tap to talk). */
    fun requestListen() {
        micRequests.trySend(Unit)
    }

    /** Closes the mic without sending anything. */
    fun stopListening() {
        armed = false
        interrupt()
    }

    private var loopJob: Job? = null
    private var parentScope: CoroutineScope? = null

    fun toggleCamera() {
        _state.update {
            it.copy(
                isCameraActive = !it.isCameraActive,
                isScreenCaptureActive = false
            )
        }
    }

    fun toggleScreenCapture() {
        if (_state.value.isScreenCaptureActive) {
            _state.update { it.copy(isScreenCaptureActive = false) }
        } else {
            _state.update {
                it.copy(
                    isScreenCaptureActive = true,
                    isCameraActive = false
                )
            }
            cameraCaptureManager.unbind()
        }
    }

    fun toggleListeningPause() {
        when (_state.value.phase) {
            VoicePhase.LISTENING -> {
                _isPaused.value = true
                _state.update { it.copy(phase = VoicePhase.PAUSED) }
            }
            VoicePhase.PAUSED -> {
                _isPaused.value = false
            }
            else -> Unit
        }
    }

    fun start(scope: CoroutineScope) {
        if (loopJob?.isActive == true) return
        parentScope = scope
        armed = keepListening || listenOnOpen
        _state.update {
            VoiceModeState(isActive = true, phase = VoicePhase.LISTENING, isCameraActive = it.isCameraActive, isScreenCaptureActive = it.isScreenCaptureActive, chatHistory = it.chatHistory)
        }
        loopJob = scope.launch {
            voiceLoop()
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        parentScope = null
        _isPaused.value = false
        ttsWrapper.stop()
        cameraCaptureManager.unbind()
        _state.value = VoiceModeState()
    }

    fun interrupt() {
        val scope = parentScope ?: return
        if (loopJob?.isActive != true) return

        ttsWrapper.stop()
        loopJob?.cancel()
        loopJob = null
        _isPaused.value = false

        _state.update {
            VoiceModeState(isActive = true, phase = VoicePhase.LISTENING, isCameraActive = it.isCameraActive, isScreenCaptureActive = it.isScreenCaptureActive, chatHistory = it.chatHistory)
        }
        loopJob = scope.launch { voiceLoop() }
    }

    fun destroy() {
        stop()
    }

    private suspend fun voiceLoop() = coroutineScope {
        val speechQueue = Channel<String>(Channel.UNLIMITED)

        val messageCollectorJob = launch {
            connection.messages.collect { msg: AssistantMessage ->
                when (msg.type) {
                    "warning" -> _state.update { it.copy(responseText = speakable(msg.content)) }
                    // An error is an answer too: it ends the wait at once instead of after the timeout.
                    else -> speechQueue.send(msg.content)
                }
            }
        }

        val statusCollectorJob = launch {
            connection.statusText.collect { label ->
                _state.update { it.copy(statusText = label) }
            }
        }
        val partialCollectorJob = launch {
            connection.partialText.collect { text -> _state.update { it.copy(partialText = text) } }
        }
        val thoughtCollectorJob = launch {
            connection.thoughts.collect { steps -> _state.update { it.copy(thoughts = steps) } }
        }

        try {
            while (isActive) {
                _isPaused.value = false

                // Tap-to-talk: sit quietly (mic closed) until the user types or taps the mic.
                if (!keepListening && !armed) {
                    _state.update {
                        it.copy(
                            phase = VoicePhase.IDLE, recognizedText = "", statusText = null,
                            errorMessage = null, amplitudeNormalized = 0f
                        )
                    }
                    var typed: String? = null
                    select<Unit> {
                        typedChannel.onReceive { typed = it }
                        micRequests.onReceive { armed = true }
                        speechQueue.onReceive { speakAndDrain(it, speechQueue, speak = false) }
                    }
                    typed?.let { handleUserText(it, viaVoice = false, speechQueue = speechQueue) }
                    continue
                }
                if (!keepListening) armed = false

                _state.update {
                    it.copy(
                        phase = VoicePhase.LISTENING,
                        recognizedText = "", responseText = "",
                        statusText = null,
                        errorMessage = null, amplitudeNormalized = 0f
                    )
                }

                val userTextChannel = Channel<String?>(1)
                var pausedDuringListen = false
                val listenJob = launch {
                    val text = listen()
                    userTextChannel.send(text)
                }

                val pauseWatcher = launch {
                    _isPaused.first { it }
                    pausedDuringListen = true
                    listenJob.cancel()
                    _isPaused.first { !it }
                    _state.update {
                        it.copy(phase = VoicePhase.LISTENING, amplitudeNormalized = 0f)
                    }
                    userTextChannel.send(null)
                }

                select<Unit> {
                    userTextChannel.onReceive { text ->
                        pauseWatcher.cancel()
                        if (!text.isNullOrBlank()) {
                            handleUserText(text, viaVoice = true, speechQueue = speechQueue)
                        } else if (pausedDuringListen) {
                            // Pause caused the null: resume listening from the top
                        } else {
                            drainSpeechQueue(speechQueue)
                        }
                    }
                    typedChannel.onReceive { text ->
                        pauseWatcher.cancel()
                        listenJob.cancel()
                        handleUserText(text, viaVoice = false, speechQueue = speechQueue)
                    }
                    speechQueue.onReceive { content ->
                        pauseWatcher.cancel()
                        listenJob.cancel()
                        speakAndDrain(content, speechQueue, speak = shouldSpeak(viaVoice = true))
                    }
                }
            }
        } finally {
            messageCollectorJob.cancel()
            statusCollectorJob.cancel()
            thoughtCollectorJob.cancel()
            partialCollectorJob.cancel()
            speechQueue.close()
        }
    }

    private fun shouldSpeak(viaVoice: Boolean): Boolean = when (speakMode) {
        "always" -> true
        "never" -> io.pixdroid.core.domain.AssistantModeStatus.readAloud()
        else -> viaVoice || io.pixdroid.core.domain.AssistantModeStatus.readAloud()
    }

    /** One user message, spoken or typed: local commands first, otherwise to the model and wait for the answer. */
    private suspend fun handleUserText(text: String, viaVoice: Boolean, speechQueue: Channel<String>) {
        // "Open chat" and "close yourself" never go to a model: no tokens, and it works offline.
        val local = LocalCommands.parse(text)
        if (local != null && onLocalCommand?.invoke(local) == true) return
        _state.update { it.copy(phase = VoicePhase.SENDING, recognizedText = text, chatHistory = it.chatHistory + ChatTurn("user", text)) }
        try {
            val base64Images = if (_state.value.isCameraActive || _state.value.isScreenCaptureActive) {
                captureAndEncode()
            } else emptyList()
            connection.send(text, base64Images, replyMode)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to send message", e)
            _state.update { it.copy(phase = VoicePhase.ERROR, errorMessage = "Failed to send") }
            delay(2000)
            return
        }
        awaitAndSpeakResponse(speechQueue, speak = shouldSpeak(viaVoice))
    }

    private sealed interface WaitResult {
        data class Message(val content: String) : WaitResult
        data object Heartbeat : WaitResult
        data object Timeout : WaitResult
    }

    private suspend fun awaitAndSpeakResponse(
        speechQueue: Channel<String>,
        speak: Boolean,
    ) = coroutineScope {
        val heartbeat = Channel<Unit>(Channel.CONFLATED)

        val statusJob = launch {
            connection.statusText.collect { label ->
                heartbeat.trySend(Unit)
            }
        }
        val stepsJob = launch { connection.thoughts.collect { heartbeat.trySend(Unit) } }
        // A long reply that is still streaming is not a silent backend.
        val partialJob = launch { connection.partialText.collect { if (it.isNotEmpty()) heartbeat.trySend(Unit) } }

        try {
            _state.update { it.copy(phase = VoicePhase.THINKING, statusText = null) }

            var hasSpoken = false
            while (true) {
                val result = select<WaitResult> {
                    speechQueue.onReceive { WaitResult.Message(it) }
                    heartbeat.onReceive { WaitResult.Heartbeat }
                    // Each status change restarts this wait, so only a silent backend runs into it.
                    onTimeout(60_000) { WaitResult.Timeout }
                }

                when (result) {
                    WaitResult.Timeout -> {
                        if (!hasSpoken) {
                            _state.update {
                                it.copy(phase = VoicePhase.ERROR, errorMessage = "Response timed out")
                            }
                            delay(2000)
                        }
                        return@coroutineScope
                    }
                    WaitResult.Heartbeat -> {
                        if (hasSpoken && connection.statusText.value == null) return@coroutineScope
                        continue
                    }
                    is WaitResult.Message -> {
                        speakAndDrain(result.content, speechQueue, speak)
                        hasSpoken = true
                        val currentStatus = connection.statusText.value
                        if (currentStatus == null) return@coroutineScope
                        _state.update {
                            it.copy(phase = VoicePhase.THINKING, statusText = currentStatus)
                        }
                    }
                }
            }
        } finally {
            statusJob.cancel()
            stepsJob.cancel()
            partialJob.cancel()
        }
    }

    /** Shows a reply (and reads it aloud when [speak] is on). The full text goes into the history untouched. */
    private suspend fun speakAndDrain(firstContent: String, speechQueue: Channel<String>, speak: Boolean) {
        val chunks = mutableListOf(firstContent)
        try {
            _state.update { it.copy(phase = VoicePhase.SPEAKING, responseText = speakable(firstContent), statusText = null) }
            if (speak) ttsWrapper.speak(spokenPart(firstContent, speechLimit))
            while (true) {
                val next = speechQueue.tryReceive().getOrNull() ?: break
                chunks.add(next)
                _state.update { it.copy(responseText = speakable(next)) }
                if (speak) ttsWrapper.speak(spokenPart(next, speechLimit))
            }
        } finally {
            val fullResponse = chunks.joinToString("\n")
            _state.update { it.copy(chatHistory = it.chatHistory + ChatTurn("assistant", fullResponse)) }
        }
    }

    private suspend fun drainSpeechQueue(speechQueue: Channel<String>) {
        val first = speechQueue.tryReceive().getOrNull() ?: return
        speakAndDrain(first, speechQueue, speak = shouldSpeak(viaVoice = true))
    }

    private suspend fun listen(retried: Boolean = false): String? {
        var finalText: String? = null
        var retry = false
        sttWrapper.startListening().collect { result ->
            when (result) {
                is SttResult.Partial -> {
                    _state.update { it.copy(recognizedText = result.text) }
                }
                is SttResult.Final -> {
                    finalText = result.text
                }
                is SttResult.RmsChanged -> {
                    val normalized = ((result.rms + 2f) / 12f).coerceIn(0f, 1f)
                    _state.update { it.copy(amplitudeNormalized = normalized) }
                }
                is SttResult.Error -> {
                    if (result.code == SpeechRecognizer.ERROR_NO_MATCH ||
                        result.code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        finalText = ""
                    } else if (shouldRetryListening(result.code, retried)) {
                        retry = true
                    } else {
                        _state.update {
                            it.copy(
                                phase = VoicePhase.ERROR,
                                errorMessage = "Speech recognition error (code=${result.code})"
                            )
                        }
                        delay(2000)
                        finalText = null
                    }
                }
            }
        }
        if (retry) {
            delay(300)
            return listen(retried = true)
        }
        return finalText
    }

    private suspend fun captureAndEncode(): List<String> {
        val attachment = when {
            _state.value.isScreenCaptureActive -> screenCaptureManager.captureFrame()
            _state.value.isCameraActive -> cameraCaptureManager.captureFrame()
            else -> null
        } ?: return emptyList()
        val uri = attachment.uri.toUri()
        return try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return emptyList()
            listOf(Base64.encodeToString(bytes, Base64.NO_WRAP))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to encode captured image", e)
            emptyList()
        }
    }

    companion object {
        private const val TAG = "AssistantManager"
    }
}
