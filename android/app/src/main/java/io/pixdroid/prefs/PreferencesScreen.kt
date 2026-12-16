package io.pixdroid.prefs

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.wake.VoiceSampleRecorder
import io.pixdroid.wake.VoskModelManager
import io.pixdroid.wake.WakeWordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppChoice(val label: String, val pkg: String)

private fun candidates(context: Context, probe: Intent): List<AppChoice> =
    context.packageManager.queryIntentActivities(probe, 0)
        .map { AppChoice(it.loadLabel(context.packageManager).toString(), it.activityInfo.packageName) }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }

@Composable
fun PreferencesScreen(onBack: () -> Unit, onOpenMemory: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PixPrefs.from(context) }
    val scope = rememberCoroutineScope()

    var calName by remember { mutableStateOf(prefs.defaultCalendarName) }
    var alarmPkg by remember { mutableStateOf(prefs.alarmPackage) }
    var navPkg by remember { mutableStateOf(prefs.navigationPackage) }
    var musicPkg by remember { mutableStateOf(prefs.musicPackage) }
    var folder by remember { mutableStateOf(PixStorage.describe(context)) }
    var wakeOn by remember { mutableStateOf(prefs.wakeEnabled) }
    var names by remember { mutableStateOf(prefs.wakeNames) }
    var engine by remember { mutableStateOf(prefs.wakeEngine) }
    var newName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var calendars by remember { mutableStateOf<List<DeviceCalendar>?>(null) }
    var appPicker by remember { mutableStateOf<Pair<String, List<AppChoice>>?>(null) }
    var modelInstalled by remember { mutableStateOf(VoskModelManager.isInstalled(context)) }
    var modelProgress by remember { mutableIntStateOf(-1) }
    var recordingName by remember { mutableStateOf<String?>(null) }
    var sampleTick by remember { mutableIntStateOf(0) }

    fun loadCalendars() {
        try {
            calendars = PixPrefs.writableCalendars(context)
            if (calendars.isNullOrEmpty()) message = "No writable calendars found on this phone."
        } catch (e: SecurityException) {
            message = "Calendar permission is missing."
        }
    }

    val calPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) loadCalendars() else message = "Calendar permission is needed to list calendars."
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
    var pendingRecord by remember { mutableStateOf<String?>(null) }

    fun record(name: String) {
        recordingName = name
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { VoiceSampleRecorder.record(context, name) } }
            recordingName = null
            sampleTick++
            message = result.fold({ "Saved a sample of \"$name\"." }, { "Recording failed: ${it.message}" })
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pendingRecord?.let { record(it) } else message = "Microphone permission is needed."
        pendingRecord = null
    }

    fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    PixScreen(title = "Preferences", onBack = onBack) {
        message?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }

        GlassCard("Calendar") {
            Text(
                calName?.let { "Events are saved to: $it" } ?: "No default: I'll ask which calendar each time.",
                color = TextPrimary,
            )
            Text("Tell me another calendar in chat and I'll use it just for that event.", color = TextTertiary,
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
                        == PackageManager.PERMISSION_GRANTED) loadCalendars()
                    else calPermission.launch(Manifest.permission.READ_CALENDAR)
                }) { Text("Choose") }
                if (calName != null) OutlinedButton(onClick = {
                    prefs.defaultCalendarId = null; prefs.defaultCalendarName = null; calName = null
                }) { Text("Clear") }
            }
        }

        GlassCard("Default apps") {
            @Composable
            fun row(label: String, pkg: String?, probe: Intent, set: (String?) -> Unit) {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        appPicker = label to candidates(context, probe)
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, color = TextPrimary)
                    Text(
                        pkg?.let { p -> runCatching {
                            context.packageManager.getApplicationLabel(
                                context.packageManager.getApplicationInfo(p, 0)).toString()
                        }.getOrDefault(p) } ?: "System default",
                        color = TextSecondary,
                    )
                }
            }
            row("Alarms & timers", alarmPkg, Intent(AlarmClock.ACTION_SHOW_ALARMS)) { alarmPkg = it }
            row("Navigation & maps", navPkg, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=cafe"))) { navPkg = it }
            row("Music", musicPkg, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)) { musicPkg = it }
        }

        GlassCard("Storage folder") {
            Text(folder, color = TextPrimary)
            Text("Wake-up voice samples and memory exports are saved here.", color = TextTertiary,
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { folderPicker.launch(null) }) { Text("Pick folder") }
                if (prefs.storageTreeUri != null) OutlinedButton(onClick = {
                    prefs.storageTreeUri = null; folder = PixStorage.describe(context)
                }) { Text("Reset") }
            }
        }

        GlassCard("Wake-up names") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Listen for my names", color = TextPrimary)
                Switch(checked = wakeOn, onCheckedChange = { on ->
                    if (on && !hasMic()) { message = "Grant microphone access first (tap Record on a name)."; return@Switch }
                    wakeOn = on; prefs.wakeEnabled = on
                    if (on) WakeWordService.start(context) else WakeWordService.stop(context)
                })
            }
            names.forEach { n ->
                val count = remember(sampleTick, n) { VoiceSampleRecorder.count(context, n) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("“$n”  ·  $count sample${if (count == 1) "" else "s"}", color = TextPrimary)
                    Row {
                        TextButton(enabled = recordingName == null, onClick = {
                            if (hasMic()) record(n) else { pendingRecord = n; micPermission.launch(Manifest.permission.RECORD_AUDIO) }
                        }) { Text(if (recordingName == n) "Recording…" else "Record") }
                        TextButton(onClick = {
                            names = names - n; prefs.wakeNames = names
                        }) { Text("Remove") }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it }, singleLine = true,
                    label = { Text("Add a name (any language)") }, modifier = Modifier.weight(1f),
                )
                Button(enabled = newName.isNotBlank(), onClick = {
                    names = (names + newName.trim()).distinct(); prefs.wakeNames = names; newName = ""
                }) { Text("Add") }
            }
            Text("Engine", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Auto", "offline" to "Offline", "google" to "Google").forEach { (k, label) ->
                    FilterChip(selected = engine == k, onClick = { engine = k; prefs.wakeEngine = k },
                        label = { Text(label) })
                }
            }
            Text(
                "Offline works on-device for English names. Other languages (such as Hebrew) use the " +
                    "phone's speech recognizer, offline if the language pack is installed, otherwise Google.",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (modelInstalled) "Offline English model installed"
                    else if (modelProgress in 0..99) "Downloading… $modelProgress%"
                    else "Offline English model not installed (40 MB)",
                    color = TextSecondary, modifier = Modifier.weight(1f),
                )
                if (!modelInstalled && modelProgress < 0) Button(onClick = {
                    modelProgress = 0
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            VoskModelManager.download(context) { p -> modelProgress = p }
                        }
                        modelInstalled = ok; modelProgress = -1
                        if (!ok) message = "Model download failed. Check your connection and try again."
                    }
                }) { Text("Download") }
            }
        }

        GlassCard("Memory") {
            Text("See, edit and export what PixDroid remembers about you.", color = TextPrimary)
            Button(onClick = onOpenMemory) { Text("Open memory") }
        }
        Spacer(Modifier.height(24.dp))
    }

    calendars?.takeIf { it.isNotEmpty() }?.let { list ->
        AlertDialog(
            onDismissRequest = { calendars = null },
            title = { Text("Default calendar") },
            text = {
                androidx.compose.foundation.layout.Column {
                    list.forEach { c ->
                        Text(
                            "${c.name}  (${c.account})",
                            modifier = Modifier.fillMaxWidth().clickable {
                                prefs.defaultCalendarId = c.id; prefs.defaultCalendarName = c.name
                                calName = c.name; calendars = null
                            }.padding(vertical = 10.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { calendars = null }) { Text("Cancel") } },
        )
    }
    appPicker?.let { (label, list) ->
        AlertDialog(
            onDismissRequest = { appPicker = null },
            title = { Text(label) },
            text = {
                androidx.compose.foundation.layout.Column(
                    Modifier.then(Modifier)
                ) {
                    Text("System default", modifier = Modifier.fillMaxWidth().clickable {
                        when (label) {
                            "Alarms & timers" -> { prefs.alarmPackage = null; alarmPkg = null }
                            "Navigation & maps" -> { prefs.navigationPackage = null; navPkg = null }
                            else -> { prefs.musicPackage = null; musicPkg = null }
                        }
                        appPicker = null
                    }.padding(vertical = 10.dp))
                    list.forEach { a ->
                        Text(a.label, modifier = Modifier.fillMaxWidth().clickable {
                            when (label) {
                                "Alarms & timers" -> { prefs.alarmPackage = a.pkg; alarmPkg = a.pkg }
                                "Navigation & maps" -> { prefs.navigationPackage = a.pkg; navPkg = a.pkg }
                                else -> { prefs.musicPackage = a.pkg; musicPkg = a.pkg }
                            }
                            appPicker = null
                        }.padding(vertical = 10.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { appPicker = null }) { Text("Cancel") } },
        )
    }
}
