package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.repository.ChatRepository

class LoadMoreMessagesUseCase(private val repository: ChatRepository) {
    operator fun invoke() {
        repository.loadMore()
    }
}
