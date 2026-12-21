package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

/** An AI service PixDroid can use: where to get a key, and the values to type. */
internal data class ModelProvider(
    val name: String,
    val free: String,
    val model: String,
    val baseUrl: String,
    val keyUrl: String,
    val note: String = "",
)

internal val MODEL_PROVIDERS = listOf(
    ModelProvider("Groq", "Free tier, very fast", "openai/gpt-oss-120b", "https://api.groq.com/openai/v1", "https://console.groq.com/keys"),
    ModelProvider("Gemini", "Free tier, good with Hebrew", "gemini/gemini-3.1-flash", "", "https://aistudio.google.com/apikey"),
    ModelProvider("Cerebras", "Free tier, very fast", "gpt-oss-120b", "https://api.cerebras.ai/v1", "https://cloud.cerebras.ai"),
    ModelProvider("OpenRouter", "Many models ending in :free, small daily cap", "openai/gpt-oss-120b:free", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys"),
    ModelProvider("Mistral", "Free Experiment tier, low limits", "mistral-small-latest", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys"),
    ModelProvider("GitHub Models", "Free with a GitHub account, tight limits", "openai/gpt-4.1-mini", "https://models.github.ai/inference", "https://github.com/settings/personal-access-tokens", "Use a GitHub token as the key."),
    ModelProvider("OpenAI", "Paid", "openai/gpt-4o", "", "https://platform.openai.com/api-keys"),
    ModelProvider("Anthropic (Claude)", "Paid", "anthropic/claude-sonnet-4-6", "", "https://console.anthropic.com/settings/keys"),
)

/** Services whose models can look at pictures. A chat-only model fails or ignores the picture. */
internal val VISION_PROVIDERS = listOf(
    ModelProvider("Gemini", "Free tier, good at reading tickets and screenshots", "gemini-3.6-flash", "https://generativelanguage.googleapis.com/v1beta/openai/", "https://aistudio.google.com/apikey", "The easiest free choice. Keep the Base URL exactly as shown. Google retires old model names, so if you get \"model not found\", pick the newest flash model from ai.google.dev."),
    ModelProvider("OpenRouter", "Free router that picks a free model, accepts pictures", "openrouter/free", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys", "Small daily cap. The model behind it can change between requests."),
    ModelProvider("Groq", "Free tier, very fast, vision models are in preview", "qwen/qwen3.8-27b", "https://api.groq.com/openai/v1", "https://console.groq.com/keys", "Groq renames its preview vision models often: if this one stops working, copy the current name from console.groq.com/docs/vision. Use the Test button on the model to check it."),
    ModelProvider("OpenAI", "Paid", "openai/gpt-4o", "", "https://platform.openai.com/api-keys"),
    ModelProvider("Anthropic (Claude)", "Paid", "anthropic/claude-sonnet-4-6", "", "https://console.anthropic.com/settings/keys"),
)

/** The "?" guide: services, example model names and where to get each API key. [onUse] fills the form with a service. */
@Composable
internal fun ModelGuideDialog(onDismiss: () -> Unit, vision: Boolean = false, onUse: ((ModelProvider) -> Unit)? = null) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (vision) "Where to get a vision model" else "Where to get a model") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    if (vision)
                        "A vision model must be able to look at pictures, so a normal chat model will not work here. Create an account, make an API key, then paste it in PixDroid with the model name below. These models are only used when a picture is involved (tickets, screenshots, pictures in emails). Save several and turn on automatic swap to roll over when one hits its limit."
                    else
                        "Create an account, make an API key, then paste it in PixDroid with the model name below. Names and free limits change, so check the service's model list if one stops working. Save several and turn on automatic swap to roll over when one hits its limit."
                )
                (if (vision) VISION_PROVIDERS else MODEL_PROVIDERS).forEach { p ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(p.name, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                        Text(p.free)
                        Text("Model: ${p.model}")
                        Text("Base URL: ${p.baseUrl.ifEmpty { "leave blank" }}")
                        if (p.note.isNotEmpty()) Text(p.note)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { runCatching { uri.openUri(p.keyUrl) } }) { Text("Get a key") }
                            if (onUse != null) TextButton(onClick = { onUse(p); onDismiss() }) { Text("Use this") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
internal fun GuideButton(onClick: () -> Unit) {
    androidx.compose.material3.IconButton(onClick = onClick) {
        Text("?", style = androidx.compose.material3.MaterialTheme.typography.titleLarge, color = io.pixdroid.core.ui.theme.NeonCyan)
    }
}
