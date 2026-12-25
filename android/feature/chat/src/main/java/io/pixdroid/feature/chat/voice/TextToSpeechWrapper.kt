package io.pixdroid.feature.chat.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.pixdroid.core.domain.model.TtsConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

class TextToSpeechWrapper(
    private val context: Context,
    ttsConfigFlow: Flow<TtsConfig>
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutex = Mutex()

    private var tts: TextToSpeech? = null
    /** Completes when the current engine can speak; replaced on an engine switch. */
    private var ready = CompletableDeferred<Unit>()
    private var currentConfig = TtsConfig()
    private var currentEnginePackage: String? = null

    init {
        scope.launch {
            ttsConfigFlow.collect { config ->
                mutex.withLock { currentConfig = config }
            }
        }

        // The engine starts once, with the user's choice (the first value arrives at once).
        scope.launch {
            ttsConfigFlow
                .distinctUntilChangedBy { it.enginePackageName }
                .collect { config ->
                    mutex.withLock { initTtsEngine(config.enginePackageName) }
                }
        }
    }

    private fun initTtsEngine(enginePackageName: String?) {
        tts?.stop()
        tts?.shutdown()
        if (ready.isCompleted) ready = CompletableDeferred()
        val signal = ready
        currentEnginePackage = enginePackageName

        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) signal.complete(Unit)
        }

        tts = if (enginePackageName != null) {
            TextToSpeech(context, listener, enginePackageName)
        } else {
            TextToSpeech(context, listener)
        }
    }

    private fun applyConfig(engine: TextToSpeech) {
        engine.setSpeechRate(currentConfig.speechRate)
        engine.setPitch(currentConfig.pitch)
        currentConfig.voiceName?.let { name ->
            engine.voices?.firstOrNull { it.name == name }?.let { engine.voice = it }
        }
    }

    /** Waits for a still-starting engine, and says long texts in pieces (Android refuses very long ones). */
    suspend fun speak(text: String): Boolean {
        withTimeoutOrNull(INIT_WAIT_MS) { ready.await() } ?: return false
        return speechChunks(text, TextToSpeech.getMaxSpeechInputLength()).all { speakOne(it) }
    }

    private suspend fun speakOne(text: String): Boolean = suspendCancellableCoroutine { cont ->
        val engine = tts
        if (engine == null) {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }

        applyConfig(engine)

        val utteranceId = UUID.randomUUID().toString()

        fun finish(id: String?, ok: Boolean) {
            if (id == utteranceId && cont.isActive) cont.resume(ok)
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = finish(id, true)
            override fun onStop(id: String?, interrupted: Boolean) = finish(id, false)

            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = finish(id, false)

            override fun onError(id: String?, errorCode: Int) = finish(id, false)
        })

        cont.invokeOnCancellation {
            engine.stop()
        }

        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) != TextToSpeech.SUCCESS) finish(utteranceId, false)
    }

    fun stop() {
        tts?.stop()
    }

    fun destroy() {
        scope.cancel()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private companion object {
        const val INIT_WAIT_MS = 4_000L
    }
}

/** Splits at sentence ends (or spaces) so that no piece is longer than [max]. */
internal fun speechChunks(text: String, max: Int): List<String> {
    val out = mutableListOf<String>()
    var rest = text
    while (rest.length > max) {
        val head = rest.take(max)
        val cut = head.lastIndexOfAny(charArrayOf('.', '!', '?', '\n', '。')).takeIf { it > max / 2 }
            ?: head.lastIndexOf(' ').takeIf { it > 0 }
            ?: (max - 1)
        out += rest.substring(0, cut + 1)
        rest = rest.substring(cut + 1)
    }
    if (rest.isNotBlank()) out += rest
    return out
}
