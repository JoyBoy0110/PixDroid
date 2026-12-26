package io.pixdroid.prefs

import android.app.TimePickerDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.component.ChoiceRow
import io.pixdroid.core.ui.component.PlainRow
import io.pixdroid.core.ui.component.SettingsGroup
import io.pixdroid.core.ui.component.SwitchRow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.koin.compose.koinInject

/** The review sections the user can switch on or off, in the order the backend understands. */
internal val REVIEW_SECTIONS = listOf(
    "calendar" to "Calendar",
    "notifications" to "Notifications",
    "memory" to "Reminders",
    "weather" to "Weather",
    "now_playing" to "Now playing",
)

internal fun isValidTime(t: String): Boolean {
    val m = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matchEntire(t) ?: return false
    return m.groupValues.size == 3
}

@Composable
fun ReviewCard(onShowReview: () -> Unit) {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val ws: WebSocketClient = koinInject()
    val chat: io.pixdroid.core.domain.repository.ChatRepository = koinInject()
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf("08:00") }
    var sections by remember { mutableStateOf(setOf("calendar", "notifications", "memory", "weather")) }
    var length by remember { mutableStateOf("normal") }
    var city by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { api.getConfig() }.onSuccess { cfg ->
            val dr = cfg["daily_review"]?.jsonObject
            if (dr != null) {
                enabled = dr["enabled"]?.jsonPrimitive?.booleanOrNull ?: false
                dr["time"]?.jsonPrimitive?.contentOrNull?.takeIf(::isValidTime)?.let { time = it }
                dr["sections"]?.jsonPrimitive?.contentOrNull?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?.takeIf { it.isNotEmpty() }?.let { sections = it.toSet() }
                dr["length"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { length = it }
                city = dr["city"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            loaded = true
        }.onFailure { status = "Could not read the backend settings yet: ${it.message}" }
    }

    var dirty by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var askCity by remember { mutableStateOf(false) }

    SettingsGroup("Daily message in its own chat") {
        SwitchRow("Send every day", "Weather, schedule and reminders", enabled, divider = false, enabled = loaded) { enabled = it; dirty = true }
        PlainRow("Time", time, onClick = {
            val (h, m) = time.split(":").map { it.toInt() }
            TimePickerDialog(context, { _, hh, mm -> time = "%02d:%02d".format(hh, mm); dirty = true }, h, m, true).show()
        })
        PlainRow("Include", REVIEW_SECTIONS.filter { it.first in sections }.joinToString { it.second }, onClick = { picking = true })
        ChoiceRow("Length", listOf("short" to "Short", "normal" to "Normal", "detailed" to "Detailed"), length) { length = it; dirty = true }
        PlainRow("City for weather", city.ifBlank { "Your location" }, onClick = { askCity = true })
        if (dirty) PlainRow("Save changes", "The backend restarts to apply them", onClick = {
            if (loaded && !busy && sections.isNotEmpty()) {
                busy = true
                scope.launch {
                    val body = buildJsonObject {
                        put("daily_review", buildJsonObject {
                            put("enabled", enabled)
                            put("time", time)
                            put("sections", REVIEW_SECTIONS.map { it.first }.filter { it in sections }.joinToString(","))
                            put("length", length)
                            put("city", city.trim())
                        })
                    }
                    status = runCatching { api.saveConfig(body) }
                        .fold({ dirty = false; "Saved. The backend restarts to apply it." }, { "Could not save: ${it.message}" })
                    busy = false
                }
            }
        })
        PlainRow("Send now", "Uses the saved settings", onClick = {
            if (loaded) scope.launch {
                val sent = ws.send(WsIncoming(content = "", type = "daily_review"))
                status = if (sent) null else "Not connected to the backend yet."
                if (sent) {
                    // The review arrives in its own chat; open it.
                    chat.selectConversation(io.pixdroid.core.domain.model.Conversation.DAILY_REVIEW_ID)
                    onShowReview()
                }
            }
        })
    }
    status?.let { Text(it, color = TextSecondary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
    if (picking) ChecklistDialog("Include", REVIEW_SECTIONS, sections, onDismiss = { picking = false }) { id ->
        // The message needs at least one section.
        val next = if (id in sections) sections - id else sections + id
        if (next.isNotEmpty()) { sections = next; dirty = true }
    }
    if (askCity) TextDialog("City for weather", "Used if location is off", initial = city, allowBlank = true, onDismiss = { askCity = false }) { value, _ ->
        city = value; dirty = true
    }
}
