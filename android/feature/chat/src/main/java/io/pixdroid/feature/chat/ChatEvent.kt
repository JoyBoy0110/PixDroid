package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ImageAttachment

sealed interface ChatEvent {
    data class OnInputChanged(val text: String) : ChatEvent
    data object OnSendClick : ChatEvent
    data object OnStopClick : ChatEvent
    data class OnImageAdded(val image: ImageAttachment) : ChatEvent
    data class OnImageRemoved(val index: Int) : ChatEvent
    data class OnMessageEdit(val text: String) : ChatEvent
    data class OnMessageReuse(val text: String) : ChatEvent
    data object OnLoadMore : ChatEvent
    data object OnNewChat : ChatEvent
    data class OnSelectChat(val id: String) : ChatEvent
    data class OnRenameChat(val id: String, val title: String) : ChatEvent
    data class OnPinChat(val id: String, val pinned: Boolean) : ChatEvent
    data class OnDeleteChat(val id: String) : ChatEvent
    data class OnChatSearch(val query: String) : ChatEvent
    data class OnError(val message: String) : ChatEvent
    data object OnErrorDismissed : ChatEvent
    data object OnVoiceModeStart : ChatEvent
    data object OnVoiceModeStop : ChatEvent
    data object OnVoiceModeInterrupt : ChatEvent
    data object OnVoiceCameraToggle : ChatEvent
}
