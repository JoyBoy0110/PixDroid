package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

/** One switchable group of phone abilities. */
internal data class ToolCategory(val key: String, val title: String, val hint: String)

internal val TOOL_CATEGORIES = listOf(
    ToolCategory("contacts", "Contacts", "Look up people so \"call dad\" works"),
    ToolCategory("communication", "Calls, messages and email", "Call, dial, text, send WhatsApp, compose email"),
    ToolCategory("calendar", "Calendar", "Read and add events"),
    ToolCategory("notifications", "Notifications", "Read notifications for summaries"),
    ToolCategory("alarm", "Alarms and timers", "Set alarms and timers"),
    ToolCategory("media", "Media", "Play music, what is playing"),
    ToolCategory("navigation", "Navigation", "Directions and maps"),
    ToolCategory("device_control", "Device control", "Flashlight, volume, brightness"),
    ToolCategory("settings", "Phone settings", "Wi-Fi, Bluetooth, do not disturb"),
    ToolCategory("web", "Web", "Open pages and search"),
    ToolCategory("clipboard", "Clipboard and notes", "Read and write the clipboard, add to your notes"),
    ToolCategory("ui", "Screen reading", "\"What is on my screen?\" (needs the accessibility service)"),
)

/** Reads `tools.android.<key>.enabled` for every category from the full config JSON. */
internal fun readToolStates(config: JsonObject): Map<String, Boolean> {
    val android = config["tools"]?.jsonObject?.get("android")?.jsonObject
    return TOOL_CATEGORIES.associate { c ->
        c.key to (android?.get(c.key)?.jsonObject?.get("enabled")?.jsonPrimitive?.booleanOrNull ?: false)
    }
}

/** Partial config that flips one category; the backend merges it into the saved config. */
internal fun toolPatch(key: String, enabled: Boolean): JsonObject = JsonObject(
    mapOf("tools" to JsonObject(mapOf("android" to JsonObject(mapOf(key to JsonObject(mapOf("enabled" to JsonPrimitive(enabled))))))))
)

@Composable
fun ToolsScreen(onBack: () -> Unit) {
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var states by remember { mutableStateOf<Map<String, Boolean>?>(null) }
    var status by remember { mutableStateOf("Loading…") }

    LaunchedEffect(Unit) {
        runCatching { readToolStates(api.getConfig()) }
            .onSuccess { states = it; status = "" }
            .onFailure { status = "Could not reach the backend: ${it.message}" }
    }

    PixScreen(title = "Tools", onBack = onBack) {
        Text(
            "Choose what the assistant may do on your phone. Changing a switch restarts the backend for a second. " +
                "Android will still ask for each permission (contacts, calling, calendar) the first time it is used.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
        val current = states
        if (current != null) GlassCard("Abilities") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TOOL_CATEGORIES.forEach { c ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.title, color = TextPrimary)
                            Text(c.hint, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = current[c.key] == true, onCheckedChange = { on ->
                            states = current + (c.key to on)
                            scope.launch {
                                runCatching { api.saveConfig(toolPatch(c.key, on)) }
                                    .onFailure { states = current; status = "Could not save: ${it.message}" }
                            }
                        })
                    }
                }
            }
        }
    }
}
