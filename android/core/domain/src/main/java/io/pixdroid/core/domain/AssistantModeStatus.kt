package io.pixdroid.core.domain

import kotlinx.coroutines.flow.MutableStateFlow

/** What screens and voice need to know about the active assistant mode. */
object AssistantModeStatus {
    /** Name of the mode seen last, or null. */
    val activeName = MutableStateFlow<String?>(null)

    /** True when the active mode wants replies read aloud. */
    @Volatile
    var readAloud: () -> Boolean = { false }
}
