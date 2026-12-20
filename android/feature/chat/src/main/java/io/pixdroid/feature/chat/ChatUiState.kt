package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.domain.model.ImageAttachment
import io.pixdroid.feature.chat.voice.VoiceModeState

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val inputText: String = "",
    val pendingImages: List<ImageAttachment> = emptyList(),
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = true,
    val error: String? = null,
    val statusLabel: String? = null,
    /** Steps of the answer being worked on (the live "Thought process"). */
    val thoughts: List<String> = emptyList(),
    val voiceModeState: VoiceModeState = VoiceModeState(),
    val streamingText: String = "",
    /** Milliseconds since the pending prompt was sent, or null when nothing is pending. */
    val waitingMs: Long? = null,
    /** How long the last answer took, shown until the next prompt. */
    val lastResponseMs: Long? = null,
    val conversations: List<io.pixdroid.core.domain.model.Conversation> = emptyList(),
    val currentConversationId: String = io.pixdroid.core.domain.model.Conversation.DEFAULT_ID,
    /** Chat ids whose messages match the search box (null = no search). */
    val chatSearchMatches: Set<String>? = null
) {
    /** Why PixDroid looks stuck (slow or failed), or null. Drives the "Ask Claude" hand-off. */
    val stuckReason: String?
        get() {
            val waiting = waitingMs
            if (waiting != null && waiting > STUCK_AFTER_MS) return "No answer after ${waiting / 1000}s"
            val latest = messages.firstOrNull() ?: return null
            if (latest.sender == io.pixdroid.core.domain.model.MessageSender.AGENT &&
                messages.getOrNull(1)?.sender == io.pixdroid.core.domain.model.MessageSender.USER &&
                looksLikeFailure(latest.content)
            ) {
                return "The last answer looks like an error"
            }
            return null
        }

    companion object {
        const val STUCK_AFTER_MS = 45_000L
        private val FAILURE_WORDS = listOf(
            "error", "failed", "timed out", "couldn't", "could not", "cannot", "can't", "unable to",
            "שגיאה", "נכשל", "לא הצלחתי", "エラー", "失敗"
        )

        fun looksLikeFailure(text: String): Boolean {
            val t = text.lowercase()
            return FAILURE_WORDS.any { t.contains(it) }
        }
    }
}
