package io.pixdroid.core.domain.model

data class ChatMessage(
    val id: String,
    val content: String,
    val sender: MessageSender,
    val images: List<ImageData> = emptyList(),
    val timestamp: Long,
    val status: MessageStatus,
    val messageType: String? = null,
    /** The steps the assistant went through for this answer (shown as "Thought process"). */
    val thoughts: List<String> = emptyList(),
    /** How long the work took, in ms (0 = unknown). */
    val thinkingMs: Long = 0
)

enum class MessageSender { USER, AGENT }

enum class MessageStatus { SENDING, SENT, FAILED, RECEIVED }
