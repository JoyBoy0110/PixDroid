package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.repository.ChatRepository
import kotlinx.coroutines.flow.StateFlow

class ObserveMessagesUseCase(private val repository: ChatRepository) {
    operator fun invoke(): StateFlow<List<ChatMessage>> = repository.messages
}
