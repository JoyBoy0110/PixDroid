package io.pixdroid.core.data.remote

/** Supplies the active personality text to every outgoing user message (set by the app). */
object PersonalitySource {
    @Volatile
    var provider: (() -> String?)? = null

    fun current(): String? = try {
        provider?.invoke()?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
