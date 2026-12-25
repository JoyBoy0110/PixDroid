package io.pixdroid.prefs

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/** Android permissions the assistant's tools depend on, as one readable block. */
internal fun permissionReport(context: Context): String {
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    fun yn(b: Boolean) = if (b) "granted" else "NOT granted"
    val listener = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    return buildString {
        appendLine("Phone permissions")
        appendLine("  contacts (READ_CONTACTS): ${yn(has(Manifest.permission.READ_CONTACTS))}")
        appendLine("  calling (CALL_PHONE): ${yn(has(Manifest.permission.CALL_PHONE))}")
        appendLine("  calendar (READ_CALENDAR): ${yn(has(Manifest.permission.READ_CALENDAR))}")
        appendLine("  location (fine): ${yn(has(Manifest.permission.ACCESS_FINE_LOCATION))}")
        appendLine("  notification access: ${if (listener) "enabled" else "NOT enabled"}")
        appendLine("  microphone: ${yn(has(Manifest.permission.RECORD_AUDIO))}")
        appendLine("  default music app: ${PixPrefs.from(context).musicPackage ?: "none"}")
    }
}

/** Lets another screen open Debug straight on a tab (the "Run self-test" button). */
object DebugNav {
    @Volatile var startTab: String? = null
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DebugScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    val controller: io.pixdroid.assistant.DeviceController = koinInject()
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(DebugNav.startTab ?: "log") }
    LaunchedEffect(Unit) { DebugNav.startTab = null }
    var text by remember { mutableStateOf("Loading…") }
    var tick by remember { mutableStateOf(0) }
    var logOn by remember { mutableStateOf(true) }
    var showNotif by remember { mutableStateOf(io.pixdroid.backend.api.BackendNotificationPrefs.isVisible(context)) }
    LaunchedEffect(Unit) {
        runCatching { api.getConfig()["debug_log"]?.jsonPrimitive?.booleanOrNull }.getOrNull()?.let { logOn = it }
    }

    LaunchedEffect(tab, tick) {
        text = "Loading…"
        if (tab == "app") { text = io.pixdroid.AppLog.text(); return@LaunchedEffect }
        if (tab == "selftest") {
            text = runCatching { SelfTest.format(SelfTest.run(context, api, controller), DebugReport.text(api)) }.getOrElse { "Self-test failed: ${it.message}" }
            return@LaunchedEffect
        }
        text = runCatching {
            val body = api.getDebugText(tab)
            if (tab == "tools") permissionReport(context) + "\nBackend\n" + body
            else if (tab == "log") DebugReport.crashBlock() + body else body
        }.getOrElse { DebugReport.crashBlock() + "Could not reach the backend: ${it.message}\n\n" + permissionReport(context) }
    }

    // The whole screen can be long; share and copy use the newest part.
    val shareText = if (text.length > 60_000) text.takeLast(60_000) else text

    PixScreen(title = "Debug", onBack = onBack) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = logOn, onCheckedChange = { on ->
                logOn = on
                scope.launch {
                    runCatching { api.saveConfig(JsonObject(mapOf("debug_log" to JsonPrimitive(on)))) }
                    tick++
                }
            })
            Text(if (logOn) "Debug log is ON" else "Debug log is OFF (nothing is recorded)", color = TextPrimary)
        }
        Button(onClick = {
            io.pixdroid.AppLog.add("assist", "test overlay requested from Debug")
            context.startActivity(Intent(context, io.pixdroid.assistant.AssistantActivity::class.java))
        }) { Text("Test assistant overlay") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = showNotif, onCheckedChange = {
                showNotif = it
                io.pixdroid.backend.api.BackendNotificationPrefs.setVisible(context, it)
            })
            Text(if (showNotif) "Backend notification: visible (debug)" else "Backend notification: hidden (quiet)", color = TextPrimary)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = tab == "selftest", onClick = { tab = "selftest" }, label = { Text("Self-test") })
            FilterChip(selected = tab == "log", onClick = { tab = "log" }, label = { Text("Log") })
            FilterChip(selected = tab == "tools", onClick = { tab = "tools" }, label = { Text("Tools and permissions") })
            FilterChip(selected = tab == "app", onClick = { tab = "app" }, label = { Text("App events") })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { tick++ }) { Text("Refresh") }
            OutlinedButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("PixDroid debug", shareText))
            }) { Text("Copy") }
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "PixDroid debug ($tab)\n\n$shareText")
                }
                context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Share") }
            if (tab == "log") OutlinedButton(onClick = {
                scope.launch { runCatching { api.clearDebugLog() }; tick++ }
            }) { Text("Clear") }
            if (tab == "app") OutlinedButton(onClick = { io.pixdroid.AppLog.clear(); tick++ }) { Text("Clear") }
        }
        Text(
            if (tab == "selftest") "Checks the things that have broken before. Costs no tokens. Copy it and send it to Claude." else if (tab == "app") "Wake-up, services and the last crash. Say the wake name, then Refresh." else if (tab == "log") "Newest at the bottom. Send a message in the chat, then Refresh." else "What the backend will offer the model, from the saved settings.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
        GlassCard(when (tab) { "log" -> "Agent log"; "app" -> "App events"; "selftest" -> "Self-test"; else -> "Tools and permissions" }) {
            Text(
                text, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            )
        }
    }
}
