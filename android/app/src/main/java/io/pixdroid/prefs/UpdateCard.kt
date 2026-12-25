package io.pixdroid.prefs

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import kotlinx.coroutines.launch

/** Update PixDroid in place (data kept), and a one-tap fresh start for when old data causes trouble. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val current = remember { Updater.currentVersion(context) }
    var news by remember { mutableStateOf<List<ChangelogEntry>>(emptyList()) }
    var all by remember { mutableStateOf<List<ChangelogEntry>?>(null) }
    var showAll by remember { mutableStateOf(false) }

    fun downloadAndInstall(i: UpdateInfo) {
        if (!Updater.canInstall(context)) {
            status = "Allow PixDroid to install apps in the screen that opens, then tap Update again."
            Updater.openInstallPermission(context); return
        }
        busy = true
        scope.launch {
            runCatching {
                val f = Updater.download(context, i) { p -> status = "Downloading… ${(p * 100).toInt()}%" }
                status = "Opening the installer…"
                Updater.install(context, f)
            }.onFailure { status = "Update failed: ${it.message}" }
            busy = false
        }
    }

    GlassCard("App update") {
        Text("Installed: $current. Updating installs over the app and keeps your chats, models and settings.", color = TextPrimary)
        info?.let { Text("New version ${it.version} is available.", color = TextPrimary) }
        if (news.isNotEmpty()) {
            Text("What changed since $current", color = TextPrimary, fontWeight = FontWeight.Bold)
            ChangelogList(news, current)
        }
        if (status.isNotEmpty()) Text(status, color = TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val i = info
            if (i != null) Button(enabled = !busy, onClick = { downloadAndInstall(i) }) { Text("Update to ${i.version}") }
            OutlinedButton(enabled = !busy, onClick = {
                busy = true; status = "Checking…"
                scope.launch {
                    runCatching { Updater.check(context) }
                        .onSuccess {
                            info = it; status = if (it == null) "You have the latest version." else ""
                            news = emptyList()
                            if (it != null) scope.launch {
                                val merged = Changelog.merge(Changelog.online(), Changelog.bundled(context))
                                news = Changelog.between(merged, current, it.version)
                            }
                        }
                        .onFailure { status = "Could not check: ${it.message}" }
                    busy = false
                }
            }) { Text("Check for updates") }
            OutlinedButton(onClick = {
                showAll = true
                scope.launch { all = Changelog.merge(Changelog.online(), Changelog.bundled(context)) }
            }) { Text("Changelog") }
        }
    }

    if (showAll) {
        val list = all ?: Changelog.bundled(context)
        AlertDialog(
            onDismissRequest = { showAll = false },
            title = { Text("Changelog") },
            text = { Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { ChangelogList(list, current) } },
            confirmButton = { TextButton(onClick = { showAll = false }) { Text("Close") } },
        )
    }

    GlassCard("Fresh start") {
        Text(
            "Wipes everything PixDroid stored on this phone for every account (chats, memory, models, settings) like a new install, without uninstalling. " +
                "Use it after an update if old data causes trouble.",
            color = TextSecondary
        )
        OutlinedButton(onClick = { confirmReset = true }) { Text("Reset app data") }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset all app data?") },
            text = { Text("This cannot be undone. PixDroid closes and starts like a fresh install.") },
            confirmButton = { TextButton(onClick = { wipeAppData(context) }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

private fun wipeAppData(context: Context) {
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).clearApplicationUserData()
}

/** Versions newest first, each with its bullet lines; the installed version is marked. */
@Composable
private fun ChangelogList(entries: List<ChangelogEntry>, current: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        entries.forEach { e ->
            Text(
                e.version + if (e.version == current) "  (installed)" else "",
                fontWeight = FontWeight.Bold, color = TextPrimary,
            )
            if (e.notes.isEmpty()) Text("No notes for this version.", color = TextSecondary)
            e.notes.forEach { Text(Changelog.styled("• $it"), color = TextSecondary) }
        }
    }
}
