package io.pixdroid.core.domain.repository

import io.pixdroid.core.domain.model.AssistantMessage
import io.pixdroid.core.domain.model.ConnectionState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface AssistantConnection {
    val messages: SharedFlow<AssistantMessage>
    val statusText: StateFlow<String?>
    /** The reply so far, while it is still being written. */
    val partialText: StateFlow<String> get() = kotlinx.coroutines.flow.MutableStateFlow("")
    /** Steps finished so far for the request in progress. */
    val thoughts: StateFlow<List<String>> get() = kotlinx.coroutines.flow.MutableStateFlow(emptyList())
    val connectionState: StateFlow<ConnectionState>

    fun connect(wsUrl: String)
    fun disconnect()
    suspend fun send(text: String, images: List<String> = emptyList(), inputMode: String = "assistant")
}
