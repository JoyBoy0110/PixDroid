package io.pixdroid.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.pixdroid.core.domain.usecase.ConnectChatUseCase
import io.pixdroid.core.domain.usecase.LoadMoreMessagesUseCase
import io.pixdroid.core.domain.usecase.ObserveConnectionUseCase
import io.pixdroid.core.domain.usecase.ObserveMessagesUseCase
import io.pixdroid.core.domain.usecase.ObserveStatusUseCase
import io.pixdroid.core.domain.usecase.ObserveStreamingUseCase
import io.pixdroid.core.domain.model.MessageSender
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import io.pixdroid.core.domain.usecase.SendMessageUseCase
import io.pixdroid.feature.chat.voice.VoiceModeManager
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ChatViewModel(
    private val sendMessage: SendMessageUseCase,
    private val observeMessages: ObserveMessagesUseCase,
    private val observeConnection: ObserveConnectionUseCase,
    private val observeStatus: ObserveStatusUseCase,
    private val observeStreaming: ObserveStreamingUseCase,
    private val loadMoreMessages: LoadMoreMessagesUseCase,
    private val connectChat: ConnectChatUseCase,
    private val voiceModeManager: VoiceModeManager,
    private val conversationsUseCase: io.pixdroid.core.domain.usecase.ManageConversationsUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val _scrollToBottom = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val scrollToBottom = _scrollToBottom.asSharedFlow()

    init {
        connectChat()

        viewModelScope.launch {
            observeMessages().collect { messages ->
                _uiState.update { it.copy(messages = messages) }
                updateWaiting(messages)
            }
        }

        viewModelScope.launch {
            conversationsUseCase.conversations.collect { list ->
                _uiState.update { it.copy(conversations = list) }
            }
        }
        viewModelScope.launch {
            conversationsUseCase.currentId.collect { id ->
                _uiState.update { it.copy(currentConversationId = id) }
            }
        }

        viewModelScope.launch {
            // Each update re-parses the whole reply, so pieces that arrive close together are drawn at once (a StateFlow drops the ones in between).
            observeStreaming().collect { text ->
                _uiState.update { it.copy(streamingText = text) }
                if (text.isNotEmpty()) delay(STREAM_FRAME_MS)
            }
        }

        viewModelScope.launch {
            observeConnection().collect { state ->
                _uiState.update { it.copy(connectionState = state) }
            }
        }

        viewModelScope.launch {
            observeStatus().collect { label ->
                _uiState.update { it.copy(statusLabel = label) }
            }
        }

        viewModelScope.launch {
            observeStatus.thoughts().collect { steps ->
                _uiState.update { it.copy(thoughts = steps) }
            }
        }

        viewModelScope.launch {
            voiceModeManager.state.collect { voiceState ->
                _uiState.update { it.copy(voiceModeState = voiceState) }
            }
        }
    }

    private var timerJob: Job? = null
    private var stoppedFor: Any? = null

    /**
     * Runs a stopwatch while the newest message is the user's (i.e. we are waiting for an
     * answer) and records the final duration when the agent replies.
     */
    private fun updateWaiting(messages: List<io.pixdroid.core.domain.model.ChatMessage>) {
        val latest = messages.firstOrNull()
        if (latest?.sender == MessageSender.USER) {
            // Stop was pressed for this message: stay idle until the next message.
            if (latest.id == stoppedFor) return
            if (timerJob?.isActive == true) return
            val start = latest.timestamp.takeIf { it > 0 } ?: System.currentTimeMillis()
            _uiState.update { it.copy(lastResponseMs = null) }
            timerJob = viewModelScope.launch {
                while (true) {
                    val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(0)
                    _uiState.update { it.copy(waitingMs = elapsed) }
                    if (elapsed > GIVE_UP_MS) break
                    delay(1000)
                }
                _uiState.update { it.copy(waitingMs = null) }
            }
        } else if (timerJob?.isActive == true) {
            timerJob?.cancel()
            _uiState.update { it.copy(lastResponseMs = it.waitingMs, waitingMs = null) }
        }
    }

    fun onEvent(event: ChatEvent) {
        when (event) {
            is ChatEvent.OnInputChanged -> {
                _uiState.update { it.copy(inputText = event.text) }
            }
            is ChatEvent.OnSendClick -> {
                val state = _uiState.value
                val text = state.inputText.trim()
                if (text.isEmpty() && state.pendingImages.isEmpty()) return
                _scrollToBottom.tryEmit(Unit)
                _uiState.update { it.copy(inputText = "", pendingImages = emptyList()) }
                viewModelScope.launch {
                    try {
                        sendMessage(text, state.pendingImages)
                    } catch (e: Exception) {
                        _uiState.update { it.copy(error = e.message) }
                    }
                }
            }
            is ChatEvent.OnStopClick -> {
                // Stop must always work in the app, even when the backend has nothing running
                // (a reply that never came leaves the app waiting and the backend idle).
                stoppedFor = _uiState.value.messages.firstOrNull()?.takeIf { it.sender == MessageSender.USER }?.id
                timerJob?.cancel()
                _uiState.update { it.copy(waitingMs = null, statusLabel = null, streamingText = "") }
                viewModelScope.launch { runCatching { sendMessage.stop() } }
            }
            is ChatEvent.OnMessageEdit -> {
                _uiState.update { it.copy(inputText = event.text) }
            }
            is ChatEvent.OnMessageReuse -> {
                if (event.text.isBlank()) return
                _scrollToBottom.tryEmit(Unit)
                viewModelScope.launch {
                    try {
                        sendMessage(event.text.trim(), emptyList())
                    } catch (e: Exception) {
                        _uiState.update { it.copy(error = e.message) }
                    }
                }
            }
            is ChatEvent.OnNewChat -> viewModelScope.launch {
                runCatching { conversationsUseCase.create() }
                _uiState.update { it.copy(inputText = "", pendingImages = emptyList(), chatSearchMatches = null) }
            }
            is ChatEvent.OnSelectChat -> {
                conversationsUseCase.select(event.id)
                _uiState.update { it.copy(inputText = "", pendingImages = emptyList(), chatSearchMatches = null) }
            }
            is ChatEvent.OnRenameChat -> viewModelScope.launch { runCatching { conversationsUseCase.rename(event.id, event.title) } }
            is ChatEvent.OnPinChat -> viewModelScope.launch { runCatching { conversationsUseCase.setPinned(event.id, event.pinned) } }
            is ChatEvent.OnDeleteChat -> viewModelScope.launch { runCatching { conversationsUseCase.delete(event.id) } }
            is ChatEvent.OnChatSearch -> viewModelScope.launch {
                val q = event.query.trim()
                val matches = if (q.isEmpty()) null else runCatching { conversationsUseCase.search(q) }.getOrDefault(emptySet())
                _uiState.update { it.copy(chatSearchMatches = matches) }
            }
            is ChatEvent.OnImageAdded -> {
                _uiState.update { it.copy(pendingImages = it.pendingImages + event.image) }
            }
            is ChatEvent.OnImageRemoved -> {
                _uiState.update {
                    it.copy(pendingImages = it.pendingImages.filterIndexed { i, _ -> i != event.index })
                }
            }
            is ChatEvent.OnLoadMore -> {
                loadMoreMessages()
            }
            is ChatEvent.OnError -> {
                _uiState.update { it.copy(error = event.message) }
            }
            is ChatEvent.OnErrorDismissed -> {
                _uiState.update { it.copy(error = null) }
            }
            is ChatEvent.OnVoiceModeStart -> {
                voiceModeManager.start(viewModelScope)
            }
            is ChatEvent.OnVoiceModeStop -> {
                voiceModeManager.stop()
            }
            is ChatEvent.OnVoiceModeInterrupt -> {
                voiceModeManager.interrupt()
            }
            is ChatEvent.OnVoiceCameraToggle -> {
                voiceModeManager.toggleCamera()
            }
        }
    }

    private companion object {
        const val GIVE_UP_MS = 2 * 60_000L
        const val STREAM_FRAME_MS = 120L
    }

    override fun onCleared() {
        super.onCleared()
        voiceModeManager.destroy()
        // The socket belongs to the process: closing it here lost messages after a swipe-away.
    }
}
