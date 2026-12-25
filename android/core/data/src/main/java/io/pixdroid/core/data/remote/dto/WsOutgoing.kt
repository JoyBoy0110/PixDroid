package io.pixdroid.core.data.remote.dto

import kotlinx.serialization.Serializable

@Serializable
data class WsOutgoing(
    val content: String,
    val type: String? = null,
    val conversation: String? = null
) {
    /** Something to keep and show, as opposed to progress, tool calls and control messages. */
    val isChatMessage: Boolean get() = type.isNullOrEmpty() || type == "warning" || type == "error"
}
