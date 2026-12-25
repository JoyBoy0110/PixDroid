package io.pixdroid.core.data.remote

import io.pixdroid.core.data.remote.dto.WsMode
import io.pixdroid.core.domain.AssistantModeStatus

/** What the app knows about the active assistant mode (set by the app, read by the chat). */
object AssistantModeSource {
    data class Active(val mode: WsMode, val readAloud: Boolean)

    @Volatile
    var provider: (() -> Active?)? = null

    fun refresh(): Active? {
        val active = try {
            provider?.invoke()
        } catch (_: Exception) {
            null
        }
        AssistantModeStatus.activeName.value = active?.mode?.name?.ifEmpty { null }
        return active
    }

    fun current(): WsMode? = refresh()?.mode

    fun readAloud(): Boolean = refresh()?.readAloud == true
}
