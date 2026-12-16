package io.pixdroid.core.domain.usecase

import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.domain.repository.ChatRepository
import kotlinx.coroutines.flow.StateFlow

class ObserveConnectionUseCase(private val repository: ChatRepository) {
    operator fun invoke(): StateFlow<ConnectionState> = repository.connectionState
}
