package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

/** A saved routine as the screen edits it. [phrases] is comma separated; [time] is HH:MM or blank. */
internal data class RoutineItem(val name: String, val phrases: String, val instructions: String, val time: String)

internal fun parseRoutines(arr: JsonArray): List<RoutineItem> = arr.map { e ->
    val o = e.jsonObject
    RoutineItem(
        name = o["name"]?.jsonPrimitive?.content.orEmpty(),
        phrases = (o["phrases"] as? JsonArray)?.joinToString(", ") { it.jsonPrimitive.content }.orEmpty(),
        instructions = o["instructions"]?.jsonPrimitive?.content.orEmpty(),
        time = o["time"]?.jsonPrimitive?.content.orEmpty(),
    )
}

internal fun routinesToJson(items: List<RoutineItem>): JsonArray = JsonArray(items.map {
    JsonObject(
        mapOf(
            "name" to JsonPrimitive(it.name.trim()),
            "phrases" to JsonArray(it.phrases.split(',').map { p -> p.trim() }.filter { p -> p.isNotEmpty() }.map(::JsonPrimitive)),
            "instructions" to JsonPrimitive(it.instructions.trim()),
            "time" to JsonPrimitive(it.time.trim()),
        )
    )
})

private val EXAMPLE = RoutineItem(
    "Good night", "night mode, לילה טוב",
    "Set an alarm for 07:00 tomorrow. Tell me my first calendar event tomorrow. Turn on do not disturb.", ""
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RoutinesScreen(onBack: () -> Unit) {
    val api: ConfigApiClient = koinInject()
    val ws: WebSocketClient = koinInject()
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<RoutineItem>>(emptyList()) }
    var status by remember { mutableStateOf("Loading…") }
    var draft by remember { mutableStateOf(RoutineItem("", "", "", "")) }

    LaunchedEffect(Unit) {
        runCatching { parseRoutines(api.getRoutines()) }
            .onSuccess { items = it; status = if (it.isEmpty()) "No routines yet." else "" }
            .onFailure { status = "Could not reach the backend: ${it.message}" }
    }

    fun save(list: List<RoutineItem>) {
        scope.launch {
            runCatching { api.saveRoutines(routinesToJson(list)) }
                .onSuccess { items = list; status = "Saved." }
                .onFailure { status = "Could not save: ${it.message}" }
        }
    }

    PixScreen(title = "Routines", onBack = onBack) {
        Text(
            "A routine is a name plus what to do, in plain words. Say or type the name (or one of its phrases) in the chat or " +
                "to the voice assistant and it runs. Add a time to run it every day. Needs the matching tools turned on.",
            color = TextSecondary
        )
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
        items.forEachIndexed { idx, r ->
            GlassCard(r.name) {
                if (r.phrases.isNotBlank()) Text("Also: ${r.phrases}", color = TextSecondary)
                if (r.time.isNotBlank()) Text("Every day at ${r.time}", color = TextSecondary)
                Text(r.instructions, color = TextPrimary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            val ok = ws.send(WsIncoming(content = r.name, conversation = "routines"))
                            status = if (ok) "Started. The result appears in the chat named Routines." else "Not connected to the backend."
                        }
                    }) { Text("Run now") }
                    OutlinedButton(onClick = { draft = r; save(items.filterIndexed { i, _ -> i != idx }) }) { Text("Edit") }
                    OutlinedButton(onClick = { save(items.filterIndexed { i, _ -> i != idx }) }) { Text("Delete") }
                }
            }
        }
        GlassCard("New routine") {
            OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("Name (e.g. Good night)") }, singleLine = true)
            OutlinedTextField(draft.phrases, { draft = draft.copy(phrases = it) }, Modifier.fillMaxWidth(), label = { Text("Other phrases, comma separated") })
            OutlinedTextField(draft.instructions, { draft = draft.copy(instructions = it.take(2000)) }, Modifier.fillMaxWidth(), minLines = 3, label = { Text("What should it do?") })
            OutlinedTextField(draft.time, { draft = draft.copy(time = it.take(5)) }, Modifier.fillMaxWidth(), label = { Text("Daily time HH:MM (optional)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = draft.name.isNotBlank() && draft.instructions.isNotBlank(), onClick = {
                    save(items + draft); draft = RoutineItem("", "", "", "")
                }) { Text("Save routine") }
                OutlinedButton(onClick = { draft = EXAMPLE }) { Text("Use example") }
            }
        }
    }
}
