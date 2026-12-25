package io.pixdroid.core.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The assistant mode sent with a message; the backend applies it to that request only. */
@Serializable
data class WsMode(
    val name: String,
    @SerialName("screen_free") val screenFree: Boolean? = null,
    val tone: String? = null,
    val off: List<String>? = null,
    val model: String? = null,
    val length: String? = null,
    /** With an empty [name]: why no mode is on ("off", "no_auto", "no_match"). */
    val why: String? = null,
)
