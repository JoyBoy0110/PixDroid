package io.pixdroid.core.domain.repository

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.domain.model.ImageAttachment
import kotlinx.coroutines.flow.StateFlow

interface ChatRepository {
    val messages: StateFlow<List<ChatMessage>>
    val connectionState: StateFlow<ConnectionState>
    val statusLabel: StateFlow<String?>
    /** Text of the reply currently being generated (empty when nothing is streaming). */
    val streamingText: StateFlow<String>
    suspend fun sendMessage(text: String, images: List<ImageAttachment> = emptyList(), inputMode: String? = null)
    fun loadMore()
    fun connect()
    fun disconnect()
}
