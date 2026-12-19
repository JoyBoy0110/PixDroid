package io.pixdroid.prefs

import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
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

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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

    GlassCard("Daily brief delivery") {
        Text(
            "A briefing at the time you choose, delivered to its own chat. Weather uses your phone's location " +
                "(or the city below). Calendar and notification sections need those tool categories enabled.",
            color = TextSecondary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Send every day", color = TextPrimary)
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Time: $time", color = TextPrimary)
            OutlinedButton(onClick = {
                val (h, m) = time.split(":").map { it.toInt() }
                TimePickerDialog(context, { _, hh, mm -> time = "%02d:%02d".format(hh, mm) }, h, m, true).show()
            }) { Text("Change") }
        }
        Text("Include", color = TextPrimary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            REVIEW_SECTIONS.forEach { (id, label) ->
                FilterChip(
                    selected = id in sections,
                    onClick = { sections = if (id in sections) sections - id else sections + id },
                    label = { Text(label) }
                )
            }
        }
        Text("Length", color = TextPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("short" to "Short", "normal" to "Normal", "detailed" to "Detailed").forEach { (id, label) ->
                FilterChip(selected = length == id, onClick = { length = id }, label = { Text(label) })
            }
        }
        OutlinedTextField(
            value = city, onValueChange = { city = it.take(60) }, singleLine = true,
            label = { Text("City for weather (used if location is off)") }, modifier = Modifier.fillMaxWidth()
        )
        status?.let { Text(it, color = TextSecondary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = loaded && !busy && sections.isNotEmpty(), onClick = {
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
                        .fold({ "Saved. The backend restarts to apply it." }, { "Could not save: ${it.message}" })
                    busy = false
                }
            }) { Text("Save") }
            OutlinedButton(enabled = loaded, onClick = {
                scope.launch {
                    val sent = ws.send(WsIncoming(content = "", type = "daily_review"))
                    status = if (sent) null else "Not connected to the backend yet."
                    if (sent) {
                        // The review arrives in its own chat; open it.
                        chat.selectConversation(io.pixdroid.core.domain.model.Conversation.DAILY_REVIEW_ID)
                        onShowReview()
                    }
                }
            }) { Text("Send now") }
        }
        Text("Send now uses the saved settings. Save first if you changed anything.", color = TextTertiary,
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
    }
}
