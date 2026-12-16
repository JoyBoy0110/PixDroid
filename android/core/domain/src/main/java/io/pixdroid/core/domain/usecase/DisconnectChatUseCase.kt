package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.repository.ChatRepository

class DisconnectChatUseCase(private val repository: ChatRepository) {
    operator fun invoke() {
        repository.disconnect()
    }
}
