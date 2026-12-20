package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.repository.ChatRepository
import kotlinx.coroutines.flow.StateFlow

class ObserveStatusUseCase(private val repository: ChatRepository) {
    operator fun invoke(): StateFlow<String?> = repository.statusLabel

    fun thoughts(): StateFlow<List<String>> = repository.thoughts
}
