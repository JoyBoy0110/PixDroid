package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.repository.ChatRepository
import kotlinx.coroutines.flow.StateFlow

class ObserveStreamingUseCase(private val repository: ChatRepository) {
    operator fun invoke(): StateFlow<String> = repository.streamingText
}
