package io.pixdroid.prefs

import io.pixdroid.AppLog
import io.pixdroid.backend.config.ConfigApiClient
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The debug log (backend log and app events) as one block, so a bad-answer report can carry it. */
object DebugReport {
    suspend fun isOn(api: ConfigApiClient): Boolean =
        runCatching { api.getConfig()["debug_log"]?.jsonPrimitive?.booleanOrNull }.getOrNull() == true

    suspend fun text(api: ConfigApiClient): String = buildString {
        appendLine("Backend log:")
        appendLine(runCatching { api.getDebugText("log") }.getOrElse { "(backend not reachable: ${it.message})" }.takeLast(8_000))
        appendLine()
        appendLine("App events:")
        append(AppLog.text().takeLast(4_000))
    }
}
