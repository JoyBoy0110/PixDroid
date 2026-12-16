package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.model.Conversation
import io.pixdroid.core.domain.repository.ChatRepository
import kotlinx.coroutines.flow.StateFlow

/** Everything the chat list needs: observe, switch, create, rename, pin, delete and search. */
class ManageConversationsUseCase(private val repository: ChatRepository) {
    val conversations: StateFlow<List<Conversation>> get() = repository.conversations
    val currentId: StateFlow<String> get() = repository.currentConversationId

    fun select(id: String) = repository.selectConversation(id)
    suspend fun create(): String = repository.createConversation()
    suspend fun rename(id: String, title: String) = repository.renameConversation(id, title)
    suspend fun setPinned(id: String, pinned: Boolean) = repository.setConversationPinned(id, pinned)
    suspend fun delete(id: String) = repository.deleteConversation(id)
    suspend fun search(query: String): Set<String> = repository.conversationsContaining(query)
}
