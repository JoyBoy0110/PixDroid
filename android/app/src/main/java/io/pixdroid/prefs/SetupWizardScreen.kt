package io.pixdroid.prefs

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** A ready-made model setup the user only has to add a key to. */
private data class Preset(val label: String, val name: String, val model: String, val baseUrl: String, val keyHint: String)

private val PRESETS = listOf(
    Preset("Groq (free tier)", "Groq", "openai/gpt-oss-120b", "https://api.groq.com/openai/v1", "console.groq.com → API Keys"),
    Preset("Cerebras (free)", "Cerebras", "gpt-oss-120b", "https://api.cerebras.ai/v1", "cloud.cerebras.ai"),
    Preset("OpenRouter (free models)", "OpenRouter", "openai/gpt-oss-120b:free", "https://openrouter.ai/api/v1", "openrouter.ai/keys"),
    Preset("Mistral (free tier)", "Mistral", "mistral-small-latest", "https://api.mistral.ai/v1", "console.mistral.ai"),
    Preset("OpenAI (paid)", "OpenAI", "openai/gpt-4o", "", "platform.openai.com → API keys"),
    Preset("Anthropic", "Claude", "anthropic/claude-sonnet-4-6", "", "console.anthropic.com → API keys"),
    Preset("Gemini", "Gemini", "gemini/gemini-3.1-flash", "", "aistudio.google.com → Get API key"),
    Preset("Other", "My model", "", "", "any OpenAI-compatible service"),
)

/**
 * First start: pick the AI model, then where PixDroid keeps recordings and memory exports.
 * Both can be changed later in Preferences, and both steps can be skipped.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SetupWizardScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PixPrefs.from(context) }
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()

    var step by remember { mutableIntStateOf(0) }
    var preset by remember { mutableStateOf(PRESETS[0]) }
    var model by remember { mutableStateOf(PRESETS[0].model) }
    var baseUrl by remember { mutableStateOf(PRESETS[0].baseUrl) }
    var key by remember { mutableStateOf("") }
    var modelStatus by remember { mutableStateOf("") }
    var haveModel by remember { mutableStateOf(false) }
    var existing by remember { mutableStateOf<List<ModelItem>>(emptyList()) }
    var added by remember { mutableStateOf<List<ModelItem>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(PixStorage.describe(context)) }

    // A model may already be saved (for example when the backend was configured before).
    LaunchedEffect(Unit) {
        runCatching { api.getModels() }.onSuccess { o ->
            val (list, _) = parseModels(o)
            existing = list
            haveModel = list.any { it.hasKey }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            prefs.storageTreeUri = uri.toString()
            folder = PixStorage.describe(context)
        }
    }

    fun finish() {
        prefs.setupShown = true
        onDone()
    }

    var guide by remember { mutableStateOf(false) }
    if (guide) ModelGuideDialog(onDismiss = { guide = false })
    PixScreen(title = "Welcome to PixDroid", onBack = { if (step > 0) step-- }, actions = { GuideButton { guide = true } }) {
        Text("Step ${step + 1} of 2", color = TextSecondary)

        if (step == 0) {
            if (io.pixdroid.BuildConfig.FLAVOR == "embedded") GoogleCard(signInOnly = true)
            GlassCard("1. Choose your AI model") {
                Text(
                    "PixDroid needs an AI model to think with. Pick a service, paste its API key and you are done. " +
                        "Add as many as you like with Add another model: if one hits a limit, PixDroid switches to the next. You can change them later in Preferences → Assistant → Models.",
                    color = TextPrimary
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.forEach { p ->
                        FilterChip(selected = preset == p, onClick = {
                            preset = p; model = p.model; baseUrl = p.baseUrl
                        }, label = { Text(p.label) })
                    }
                }
                Text("Get a key at: ${preset.keyHint}", color = TextSecondary)
                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true)
                OutlinedTextField(
                    key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API key") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("Base URL (blank for OpenAI, Anthropic, Gemini)") }, singleLine = true)
                if (haveModel) Text("A model with a key is already saved, you can skip this step.", color = TextSecondary)
                if (modelStatus.isNotEmpty()) Text(modelStatus, color = TextSecondary)
                added.forEach { Text("\u2713 ${it.name}: ${it.model}", color = TextPrimary) }
                val formReady = model.isNotBlank() && key.isNotBlank()
                fun currentItem() = ModelItem(uniqueName(preset.name, added.map { it.name }), model, baseUrl, "", key)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !saving && formReady, onClick = {
                        added = added + currentItem()
                        key = ""; model = preset.model; baseUrl = preset.baseUrl
                        modelStatus = "Added. Pick another service or continue."
                    }) { Text("Add another model") }
                    Button(enabled = !saving && (formReady || added.isNotEmpty()), onClick = {
                        saving = true; modelStatus = "Saving…"
                        val all = added + if (formReady) listOf(currentItem()) else emptyList()
                        scope.launch {
                            val merged = mergeModels(existing, all)
                            runCatching { api.saveModels(modelsToJson(merged, true)) }
                                .onSuccess { modelStatus = ""; step = 1 }
                                .onFailure { modelStatus = "Could not save: ${it.message}. Check the model names and keys, or skip and set them later." }
                            saving = false
                        }
                    }) { Text(if (added.size + (if (formReady) 1 else 0) > 1) "Save all and continue" else "Save and continue") }
                    OutlinedButton(onClick = { step = 1 }) { Text(if (haveModel) "Continue" else "Skip for now") }
                }
            }
        } else {
            GlassCard("2. Where should PixDroid keep files?") {
                Text(
                    "Voice recordings and memory exports are saved in a folder. Choose one you can reach from your file manager, " +
                        "or keep the private app folder.",
                    color = TextPrimary
                )
                Text(folder, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { folderPicker.launch(null) }) { Text("Pick a folder") }
                    if (prefs.storageTreeUri != null) {
                        OutlinedButton(onClick = { prefs.storageTreeUri = null; folder = PixStorage.describe(context) }) { Text("Use the app folder") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { finish() }) { Text("Finish") }
                }
            }
        }
    }
}
