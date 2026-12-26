package io.pixdroid.prefs

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val MAX_FILE = 256 * 1024
private const val DRIVE_APP = "com.google.android.apps.docs"

/** The system picker, opened straight in the Drive app. */
private class PickFromDrive : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input).setPackage(DRIVE_APP)
}

private fun readText(context: Context, uri: Uri): String {
    val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
        val buf = ByteArray(MAX_FILE + 1)
        var n = 0
        while (n < buf.size) {
            val got = input.read(buf, n, buf.size - n)
            if (got < 0) break
            n += got
        }
        require(n <= MAX_FILE) { "too large" }
        buf.copyOf(n)
    }
    return String(bytes, Charsets.UTF_8)
}

internal fun reportLines(report: JsonObject, key: String): List<String> =
    (report[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }

/** Export the model list to a .md file, or import one after a preview. Keys are never logged. */
@Composable
internal fun ModelFileCard(api: ConfigApiClient, onImported: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var withKeys by rememberSaveable { mutableStateOf(true) }
    var explain by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<String, JsonObject>?>(null) }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                val md = api.exportModels(withKeys)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(md.toByteArray()) }
                }
            }.fold({ "Exported." }, { "Could not export the models." })
        }
    }
    fun read(uri: Uri?) {
        if (uri == null) return
        scope.launch {
            runCatching {
                val md = withContext(Dispatchers.IO) { readText(context, uri) }
                md to api.importModels(md, apply = false)
            }.onSuccess { preview = it; message = "" }
                .onFailure { message = "This file could not be imported: it is not a PixDroid model list. Nothing was changed." }
        }
    }
    val fromDevice = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { read(it) }
    val fromDrive = rememberLauncherForActivityResult(PickFromDrive()) { read(it) }

    GlassCard("Model list file") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { withKeys = true; exporting = true }) { Text("Export") }
            OutlinedButton(onClick = { explain = false; importing = true }) { Text("Import") }
        }
        if (message.isNotEmpty()) Text(message, color = TextSecondary)
    }

    if (exporting) AlertDialog(
        onDismissRequest = { exporting = false },
        title = { Text("Export models") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = withKeys, onCheckedChange = { withKeys = it })
                    Text("Include API keys", color = TextPrimary)
                }
                if (withKeys) Text("Warning: the keys are saved as plain text. Anyone who can open the file can use them.")
            }
        },
        confirmButton = { TextButton(onClick = { exporting = false; saveFile.launch("pixdroid-models.md") }) { Text("Choose location") } },
        dismissButton = { TextButton(onClick = { exporting = false }) { Text("Cancel") } },
    )

    if (importing) AlertDialog(
        onDismissRequest = { importing = false },
        title = { Text("Import models") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Models without an API key won't be imported.", Modifier.weight(1f))
                    TextButton(onClick = { explain = !explain }) { Text("?") }
                }
                if (explain) Text("A service with an empty apiKey in the file is skipped. Cloudflare also needs its accountId. Your saved models are never deleted.")
                Button(onClick = { importing = false; fromDevice.launch(arrayOf("*/*")) }) { Text("Device files") }
                OutlinedButton(onClick = {
                    importing = false
                    try {
                        fromDrive.launch("*/*")
                    } catch (_: ActivityNotFoundException) {
                        fromDevice.launch(arrayOf("*/*"))
                    }
                }) { Text("Google Drive") }
            }
        },
        confirmButton = { TextButton(onClick = { importing = false }) { Text("Cancel") } },
    )

    preview?.let { (md, report) ->
        val sections = listOf("added" to "Will be added", "updated" to "Will be updated", "skipped" to "Skipped")
        val changes = reportLines(report, "added").size + reportLines(report, "updated").size
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Import preview") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    sections.forEach { (key, title) ->
                        val lines = reportLines(report, key)
                        Text("$title: ${lines.size}")
                        lines.forEach { Text("• $it", color = TextSecondary) }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = changes > 0, onClick = {
                    preview = null
                    scope.launch {
                        runCatching { api.importModels(md, apply = true) }
                            .onSuccess { message = "Imported."; onImported() }
                            .onFailure { message = "Could not import the models. Nothing was changed." }
                    }
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("Cancel") } },
        )
    }
}
