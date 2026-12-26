package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.compose.koinInject

/** A saved model as the screen edits it. [apiKey] is blank unless the user typed a new one (blank keeps the saved key). */
internal data class ModelItem(
    val name: String,
    val model: String,
    val baseUrl: String = "",
    val visionModel: String = "",
    val apiKey: String = "",
    val hasKey: Boolean = false,
    val active: Boolean = false,
    val cooling: Int = 0,
    val vision: Boolean = false,
    val disabled: Boolean = false,
)

internal fun parseModels(o: JsonObject): Pair<List<ModelItem>, Boolean> {
    val list = (o["profiles"] as? JsonArray).orEmpty().map { e ->
        val p = e.jsonObject
        ModelItem(
            name = p["name"]?.jsonPrimitive?.content.orEmpty(),
            model = p["model"]?.jsonPrimitive?.content.orEmpty(),
            baseUrl = p["base_url"]?.jsonPrimitive?.content.orEmpty(),
            visionModel = p["vision_model"]?.jsonPrimitive?.content.orEmpty(),
            hasKey = p["has_key"]?.jsonPrimitive?.booleanOrNull == true,
            active = p["active"]?.jsonPrimitive?.booleanOrNull == true,
            cooling = p["cooling_seconds"]?.jsonPrimitive?.intOrNull ?: 0,
            vision = p["vision"]?.jsonPrimitive?.booleanOrNull == true,
            disabled = p["disabled"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }
    return list to (o["auto_swap"]?.jsonPrimitive?.booleanOrNull ?: true)
}

internal fun modelsToJson(items: List<ModelItem>, auto: Boolean): JsonObject = JsonObject(
    mapOf(
        "profiles" to JsonArray(items.map {
            JsonObject(
                mapOf(
                    "name" to JsonPrimitive(it.name.trim()),
                    "model" to JsonPrimitive(it.model.trim()),
                    "base_url" to JsonPrimitive(it.baseUrl.trim()),
                    "vision_model" to JsonPrimitive(it.visionModel.trim()),
                    "api_key" to JsonPrimitive(it.apiKey.trim()),
                    "vision" to JsonPrimitive(it.vision),
                    "disabled" to JsonPrimitive(it.disabled),
                )
            )
        }),
        "active" to JsonPrimitive(items.firstOrNull { it.active }?.name ?: items.firstOrNull()?.name.orEmpty()),
        "auto_swap" to JsonPrimitive(auto),
    )
)

/** Existing profiles first (their saved keys are kept), then the new ones. A new model with an existing name replaces it. The first new model becomes active. */
internal fun mergeModels(existing: List<ModelItem>, added: List<ModelItem>): List<ModelItem> {
    if (added.isEmpty()) return existing
    val names = added.map { it.name }.toSet()
    val kept = existing.filter { it.name !in names }.map { it.copy(active = false) }
    return kept + added.mapIndexed { i, m -> m.copy(active = i == 0) }
}

internal fun uniqueName(base: String, taken: List<String>): String {
    if (base !in taken) return base
    var i = 2
    while ("$base $i" in taken) i++
    return "$base $i"
}

/** Draws dots in the empty key field so a saved key does not look missing. The value stays blank, which keeps the saved key. */
internal val SavedKeyDots = VisualTransformation { text ->
    if (text.isNotEmpty()) PasswordVisualTransformation().filter(text)
    else TransformedText(AnnotatedString("\u2022".repeat(12)), object : OffsetMapping {
        override fun originalToTransformed(offset: Int) = 0
        override fun transformedToOriginal(offset: Int) = 0
    })
}

private val GROQ = ModelItem("Groq", "openai/gpt-oss-120b", "https://api.groq.com/openai/v1")
private val GEMINI_VISION = ModelItem("Gemini vision", "gemini-3.6-flash", "https://generativelanguage.googleapis.com/v1beta/openai/")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(onBack: () -> Unit, vision: Boolean = false) {
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ModelItem>>(emptyList()) }
    var auto by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("Loading…") }
    var draft by remember { mutableStateOf(ModelItem("", "")) }
    var editing by remember { mutableStateOf(false) }

    fun apply(o: JsonObject, note: String) {
        val (list, a) = parseModels(o)
        items = list; auto = a
        status = note.ifEmpty { if (list.isEmpty()) "No saved models yet. The model from the LLM settings keeps working." else "" }
    }

    LaunchedEffect(Unit) {
        runCatching { api.getModels(vision) }
            .onSuccess { apply(it, "") }
            .onFailure { status = "Could not reach the backend: ${it.message}" }
    }
    // Keep the "cooling down" counters fresh while the screen is open.
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            runCatching { api.getModels(vision) }.onSuccess { o -> val (list, a) = parseModels(o); items = list; auto = a }
        }
    }

    fun save(list: List<ModelItem>, a: Boolean, note: String = "Saved.") {
        scope.launch {
            runCatching { api.saveModels(modelsToJson(list, a), vision) }
                .onSuccess { apply(it, note) }
                .onFailure { status = "Could not save: ${it.message}" }
        }
    }

    var guide by remember { mutableStateOf(false) }
    if (guide) ModelGuideDialog(onDismiss = { guide = false }, vision = vision, onUse = { p ->
        draft = ModelItem(uniqueName(p.name, items.map { it.name }), p.model, p.baseUrl)
        editing = false
        status = "Filled in ${p.name}. Paste your API key below and press Save."
    })
    PixScreen(title = if (vision) "Vision model" else "General model", onBack = onBack, actions = { GuideButton { guide = true } }) {
        if (vision) Text(
            "These models are used only when a picture is involved: reading a ticket or screenshot, a picture in an email, " +
                "or anything you show the assistant. They are completely separate from your General models: their own list, " +
                "their own active model and their own automatic swap. Pick models that can see images. With none saved, " +
                "pictures go to your General model.",
            color = TextSecondary
        ) else Text(
            "Save the AI models you use for chatting and everything written. Tap Use to switch instantly, no restart. With automatic swap on, if the active " +
                "model is rate limited, down or rejects the key, PixDroid tries the next saved model on its own and " +
                "skips the failed one for 5 minutes. Order matters: the list is the fallback order after the active one.",
            color = TextSecondary
        )
        GlassCard("Automatic swap") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = auto, onCheckedChange = { auto = it; if (items.isNotEmpty()) save(items, it) })
                Text(if (auto) "On: fall back to the next model when one fails" else "Off: only the active model is used", color = TextPrimary)
            }
        }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
        if (!vision) ModelFileCard(api) {
            scope.launch {
                runCatching { api.getModels(false) }.onSuccess { apply(it, "Imported.") }
            }
        }
        items.forEachIndexed { idx, m ->
            GlassCard(m.name + (if (m.active) "  ·  active" else "") + (if (m.disabled) "  ·  off" else "")) {
                if (m.vision) Text("Vision", color = NeonCyan)
                Text(m.model, color = TextPrimary)
                if (m.baseUrl.isNotBlank()) Text(m.baseUrl, color = TextSecondary)
                if (!m.hasKey) Text("No API key saved", color = TextSecondary)
                if (m.cooling > 0) Text("Failed recently, skipped for ${m.cooling / 60 + 1} min", color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!m.active && !m.disabled) {
                        Button(onClick = {
                            scope.launch {
                                runCatching { api.activateModel(m.name, vision) }
                                    .onSuccess { apply(it, "Now using ${m.name}.") }
                                    .onFailure { status = "Could not switch: ${it.message}" }
                            }
                        }) { Text("Use") }
                    }
                    if (vision) OutlinedButton(onClick = {
                        status = "Testing ${m.name}…"
                        scope.launch {
                            runCatching { api.testVisionModel(m.name) }
                                .onSuccess { r ->
                                    val ok = (r["ok"] as? JsonPrimitive)?.content == "true"
                                    val msg = (r["message"] as? JsonPrimitive)?.content.orEmpty()
                                    status = if (ok) "${m.name}: $msg" else "${m.name} failed: $msg"
                                }
                                .onFailure { status = "Could not test ${m.name}: ${it.message}" }
                        }
                    }) { Text("Test") }
                    OutlinedButton(onClick = { draft = m; editing = true }) { Text("Edit") }
                    if (!vision) OutlinedButton(onClick = {
                        save(items.map { if (it.name == m.name) it.copy(disabled = !m.disabled) else it }, auto,
                            if (m.disabled) "Turned on." else "Turned off.")
                    }) { Text(if (m.disabled) "Turn on" else "Turn off") }
                    if (idx > 0) OutlinedButton(onClick = {
                        save(items.toMutableList().also { it.add(idx - 1, it.removeAt(idx)) }, auto, "Order changed.")
                    }) { Text("Up") }
                    OutlinedButton(onClick = {
                        val rest = items.filterIndexed { i, _ -> i != idx }
                        val fixed = if (m.active && rest.isNotEmpty()) rest.mapIndexed { i, r -> r.copy(active = i == 0) } else rest
                        save(fixed, auto, "Deleted.")
                    }) { Text("Delete") }
                }
            }
        }
        GlassCard(if (editing) "Edit model" else "Add a model") {
            OutlinedTextField(draft.name, { draft = draft.copy(name = it.take(40)) }, Modifier.fillMaxWidth(), label = { Text("Name (e.g. Fast, Smart)") }, singleLine = true, enabled = !editing)
            OutlinedTextField(draft.model, { draft = draft.copy(model = it) }, Modifier.fillMaxWidth(), label = { Text("Model (e.g. openai/gpt-oss-120b)") }, singleLine = true)
            OutlinedTextField(
                draft.apiKey, { draft = draft.copy(apiKey = it) }, Modifier.fillMaxWidth(),
                label = { Text(if (editing && draft.hasKey) "API key (saved, type to replace)" else "API key") },
                singleLine = true, visualTransformation = if (editing && draft.hasKey) SavedKeyDots else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            )
            OutlinedTextField(draft.baseUrl, { draft = draft.copy(baseUrl = it) }, Modifier.fillMaxWidth(), label = { Text("Base URL (blank for OpenAI, Anthropic, Gemini)") }, singleLine = true)
            if (!vision && editing) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = draft.vision, onCheckedChange = { draft = draft.copy(vision = it) })
                Text("Vision: this model reads pictures", color = TextPrimary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = draft.name.isNotBlank() && draft.model.isNotBlank(), onClick = {
                    val next = if (editing) items.map { if (it.name == draft.name) draft.copy(active = it.active) else it }
                    else items + draft.copy(active = items.isEmpty())
                    save(next, auto)
                    draft = ModelItem("", ""); editing = false
                }) { Text(if (editing) "Save changes" else "Add model") }
                if (editing) OutlinedButton(onClick = { draft = ModelItem("", ""); editing = false }) { Text("Cancel") }
                else OutlinedButton(onClick = { draft = if (vision) GEMINI_VISION else GROQ }) { Text(if (vision) "Use Gemini example" else "Use Groq example") }
            }
        }
    }
}
