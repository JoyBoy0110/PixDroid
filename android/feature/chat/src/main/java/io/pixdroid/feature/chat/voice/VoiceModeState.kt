package io.pixdroid.feature.chat.voice

import io.pixdroid.core.domain.model.VoicePhase

data class ChatTurn(val role: String, val text: String)

data class VoiceModeState(
    val isActive: Boolean = false,
    val phase: VoicePhase = VoicePhase.IDLE,
    val recognizedText: String = "",
    val responseText: String = "",
    val statusText: String? = null,
    /** Steps finished so far for the request in progress (overlay shows the latest). */
    val thoughts: List<String> = emptyList(),
    val errorMessage: String? = null,
    val amplitudeNormalized: Float = 0f,
    val isCameraActive: Boolean = false,
    val isScreenCaptureActive: Boolean = false,
    val chatHistory: List<ChatTurn> = emptyList(),
    /** The reply so far, while it streams in. */
    val partialText: String = ""
)
