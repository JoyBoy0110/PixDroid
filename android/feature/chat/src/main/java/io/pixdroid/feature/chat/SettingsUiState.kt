package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.TtsConfig
import io.pixdroid.core.domain.model.TtsEngineInfo
import io.pixdroid.core.domain.model.TtsVoiceInfo

data class SettingsUiState(
    val ttsConfig: TtsConfig = TtsConfig(),
    val availableEngines: List<TtsEngineInfo> = emptyList(),
    val availableVoices: List<TtsVoiceInfo> = emptyList(),
    val isTesting: Boolean = false
)
