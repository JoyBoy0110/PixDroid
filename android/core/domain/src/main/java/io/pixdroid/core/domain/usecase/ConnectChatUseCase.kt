package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.repository.ChatRepository

class ConnectChatUseCase(private val repository: ChatRepository) {
    operator fun invoke() {
        repository.connect()
    }
}
