package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.domain.model.ImageAttachment
import io.pixdroid.feature.chat.voice.VoiceModeState

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val inputText: String = "",
    val pendingImages: List<ImageAttachment> = emptyList(),
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = true,
    val error: String? = null,
    val statusLabel: String? = null,
    val voiceModeState: VoiceModeState = VoiceModeState()
)
