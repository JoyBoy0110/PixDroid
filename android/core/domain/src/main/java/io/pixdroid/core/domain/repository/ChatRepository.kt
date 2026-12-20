package io.pixdroid.core.domain.repository

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.Conversation
import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.domain.model.ImageAttachment
import kotlinx.coroutines.flow.StateFlow

interface ChatRepository {
    val messages: StateFlow<List<ChatMessage>>
    val connectionState: StateFlow<ConnectionState>
    val statusLabel: StateFlow<String?>
    /** The steps of the answer being worked on right now (empty when idle). */
    val thoughts: StateFlow<List<String>> get() = kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    /** Text of the reply currently being generated (empty when nothing is streaming). */
    val streamingText: StateFlow<String>
    /** All chats: pinned first, then newest. */
    val conversations: StateFlow<List<Conversation>>
    val currentConversationId: StateFlow<String>
    fun selectConversation(id: String)
    /** Creates an empty chat, switches to it and returns its id. */
    suspend fun createConversation(): String
    suspend fun renameConversation(id: String, title: String)
    suspend fun setConversationPinned(id: String, pinned: Boolean)
    suspend fun deleteConversation(id: String)
    /** Ids of chats whose messages contain [query]. */
    suspend fun conversationsContaining(query: String): Set<String>
    suspend fun sendMessage(text: String, images: List<ImageAttachment> = emptyList(), inputMode: String? = null)
    /** Asks the backend to cancel the request running in the current chat. */
    suspend fun stopGenerating()
    fun loadMore()
    fun connect()
    fun disconnect()
}
