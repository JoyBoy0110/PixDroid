package io.pixdroid.prefs

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.util.Locale

/** A language the Translate screen offers: [name] is what the model is told, [tag] drives speech. */
internal data class Lang(val name: String, val tag: String)

internal val TRANSLATE_LANGUAGES = listOf(
    Lang("Hebrew", "he-IL"), Lang("English", "en-US"), Lang("Arabic", "ar-SA"), Lang("Russian", "ru-RU"),
    Lang("Spanish", "es-ES"), Lang("French", "fr-FR"), Lang("German", "de-DE"), Lang("Italian", "it-IT"),
    Lang("Portuguese", "pt-PT"), Lang("Japanese", "ja-JP"), Lang("Chinese", "zh-CN"), Lang("Hindi", "hi-IN"),
    Lang("Turkish", "tr-TR"), Lang("Ukrainian", "uk-UA"), Lang("Korean", "ko-KR"),
)

/** Picks the first speech-recognition hypothesis, or null if there is none. */
internal fun firstHeard(results: List<String>?): String? = results?.firstOrNull { it.isNotBlank() }?.trim()

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TranslateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val scope = rememberCoroutineScope()
    var a by remember { mutableStateOf(TRANSLATE_LANGUAGES[0]) }
    var b by remember { mutableStateOf(TRANSLATE_LANGUAGES[1]) }
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var speakFrom by remember { mutableStateOf(a) } // language of the next microphone capture
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember { arrayOfNulls<TextToSpeech>(1) }

    DisposableEffect(Unit) {
        tts[0] = TextToSpeech(context) { ttsReady = it == TextToSpeech.SUCCESS }
        onDispose { tts[0]?.shutdown() }
    }

    fun speak(text: String, lang: Lang) {
        val t = tts[0] ?: return
        if (!ttsReady) return
        t.language = Locale.forLanguageTag(lang.tag)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pix-translate")
    }

    fun run(text: String, from: Lang, to: Lang, aloud: Boolean) {
        if (text.isBlank()) return
        busy = true; error = ""
        scope.launch {
            runCatching { api.translate(text, from.name, to.name) }
                .onSuccess { output = it; if (aloud) speak(it, to) }
                .onFailure { error = "Could not translate: ${it.message}" }
            busy = false
        }
    }

    val mic = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val heard = firstHeard(res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)) ?: return@rememberLauncherForActivityResult
        input = heard
        val to = if (speakFrom == a) b else a
        run(heard, speakFrom, to, aloud = true)
    }

    fun listen(from: Lang) {
        speakFrom = from
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, from.tag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { mic.launch(i) }.onFailure { error = "No speech recognizer on this phone." }
    }

    PixScreen(title = "Translate", onBack = onBack) {
        Text("Pick two languages. Tap a microphone to speak in that language; the other language is spoken back.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        GlassCard("Languages") {
            Text("Language A", color = TextSecondary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TRANSLATE_LANGUAGES.forEach { l -> FilterChip(selected = a == l, onClick = { a = l }, label = { Text(l.name) }) }
            }
            Text("Language B", color = TextSecondary)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TRANSLATE_LANGUAGES.forEach { l -> FilterChip(selected = b == l, onClick = { b = l }, label = { Text(l.name) }) }
            }
        }
        GlassCard("Conversation") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { listen(a) }, enabled = !busy) { Text("🎤 ${a.name}") }
                Button(onClick = { listen(b) }, enabled = !busy) { Text("🎤 ${b.name}") }
            }
        }
        GlassCard("Text") {
            OutlinedTextField(
                value = input, onValueChange = { input = it.take(4000) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Type or paste text (language is detected)") }, minLines = 2,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && input.isNotBlank(), onClick = { run(input, Lang("auto", ""), b, aloud = false) }) {
                    Text("→ ${b.name}")
                }
                OutlinedButton(enabled = !busy && input.isNotBlank(), onClick = { run(input, Lang("auto", ""), a, aloud = false) }) {
                    Text("→ ${a.name}")
                }
            }
        }
        if (busy) Text("Translating…", color = TextSecondary)
        if (error.isNotEmpty()) Text(error, color = TextSecondary)
        if (output.isNotEmpty()) GlassCard("Translation") {
            Text(output, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { speak(output, if (speakFrom == a) b else a) }) { Text("🔊 Speak") }
                OutlinedButton(onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("translation", output))
                }) { Text("Copy") }
            }
        }
    }
}
