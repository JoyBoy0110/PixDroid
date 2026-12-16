package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where the embedded backend keeps long-term memory (HOME is the app's files dir). */
private fun memoryFile(context: android.content.Context) =
    File(context.filesDir, ".pixdroid/data/memory/MEMORY.md")

@Composable
fun MemoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val file = remember { memoryFile(context) }
    var text by remember { mutableStateOf(runCatching { file.readText() }.getOrDefault("")) }
    var status by remember { mutableStateOf<String?>(null) }

    PixScreen(title = "Memory", onBack = onBack) {
        GlassCard {
            Text(
                "Things I've learned about you. Ask me to \"remember\" something and it lands here. " +
                    "You can fix or delete anything.",
                color = TextSecondary,
            )
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp),
                placeholder = { Text("Nothing remembered yet.") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    status = runCatching {
                        file.parentFile?.mkdirs(); file.writeText(text); "Saved."
                    }.getOrElse { "Save failed: ${it.message}" }
                }) { Text("Save") }
                OutlinedButton(onClick = {
                    status = runCatching {
                        val name = "pixdroid-memory-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".md"
                        PixStorage.openOutput(context, "memory", name, "text/markdown")!!.use { it.write(text.toByteArray()) }
                        "Exported to ${PixStorage.describe(context)}/memory/$name"
                    }.getOrElse { "Export failed: ${it.message}" }
                }) { Text("Export") }
            }
            status?.let { Text(it, color = TextTertiary) }
        }
    }
}
