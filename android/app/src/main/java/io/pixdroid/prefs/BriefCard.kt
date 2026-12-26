package io.pixdroid.prefs

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.Role
import io.pixdroid.assistant.NotificationStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.brief.BRIEF_CARDS
import io.pixdroid.brief.BriefPopup
import io.pixdroid.core.ui.component.PlainRow
import io.pixdroid.core.ui.component.SettingsGroup
import io.pixdroid.core.ui.component.SwitchRow
import io.pixdroid.widget.refreshWidgets

/** Which cards the daily brief shows, and the once-a-day pop-up when the phone is unlocked. */
@Composable
fun BriefCard(prefs: PixPrefs) {
    val context = LocalContext.current
    var cards by remember { mutableStateOf(prefs.briefCards) }
    var parts by remember { mutableStateOf(prefs.briefWeatherParts) }
    var popup by remember { mutableStateOf(prefs.briefPopupOn) }
    var time by remember { mutableStateOf(prefs.briefPopupTime) }
    var picking by remember { mutableStateOf<String?>(null) }
    val overlaySettings = {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    SettingsGroup("Pop-up") {
        SwitchRow("Pop-up when I unlock my phone", "Once a day", popup, divider = false) {
            popup = it; prefs.briefPopupOn = it
            if (it && !Settings.canDrawOverlays(context)) overlaySettings()
        }
        PlainRow("Not before", time, onClick = {
            val (h, m) = time.split(":").map { it.toInt() }
            TimePickerDialog(context, { _, hh, mm -> time = "%02d:%02d".format(hh, mm); prefs.briefPopupTime = time }, h, m, true).show()
        })
        PlainRow("Show the pop-up now", "Doesn’t use up today’s", onClick = {
            if (Settings.canDrawOverlays(context)) BriefPopup.show(context, force = true) else overlaySettings()
        })
    }
    SettingsGroup("On the page, widget and pop-up") {
        PlainRow("Cards", BRIEF_CARDS.filter { it.first in cards }.joinToString { it.second }.ifEmpty { "None" }, divider = false, onClick = { picking = "cards" })
        if ("weather" in cards) PlainRow("What the weather card shows", io.pixdroid.brief.WEATHER_PARTS.filter { it.first in parts }.joinToString { it.second }.ifEmpty { "Nothing extra" }, onClick = { picking = "weather" })
        IgnoredApps(prefs)
    }
    when (picking) {
        "cards" -> ChecklistDialog("Cards", BRIEF_CARDS, cards, onDismiss = { picking = null }) { id ->
            cards = if (id in cards) cards - id else cards + id
            prefs.briefCards = cards
            refreshWidgets(context)
        }
        "weather" -> ChecklistDialog("Weather card", io.pixdroid.brief.WEATHER_PARTS, parts, onDismiss = { picking = null }) { id ->
            parts = if (id in parts) parts - id else parts + id
            prefs.briefWeatherParts = parts
            refreshWidgets(context)
        }
    }
}

/** Picks the apps whose notifications the brief leaves out. */
@Composable
private fun IgnoredApps(prefs: PixPrefs) {
    val context = LocalContext.current
    var ignored by remember { mutableStateOf(prefs.briefIgnoredApps) }
    var open by remember { mutableStateOf(false) }
    PlainRow("Ignore alerts from apps", if (ignored.isEmpty()) "None" else "${ignored.size} ignored", onClick = { open = true })
    if (!open) return
    var apps by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }
            // Apps without an icon can still send alerts, so add whoever sent one and whatever is already ignored.
            (launchable + NotificationStore.snapshot().map { it.packageName } + ignored).distinct()
                .filter { it != context.packageName }
                .map { pkg -> pkg to (runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() ?: pkg) }
                // Ignored ones first, as they were when the list opened.
                .sortedWith(compareBy({ it.first !in ignored }, { it.second.lowercase() }))
        }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Done") } },
        title = { Text("Ignore alerts from") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val all = apps
                if (all == null) Text("Loading apps…")
                else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(all.filter { it.second.contains(query.trim(), ignoreCase = true) }, key = { it.first }) { (pkg, label) ->
                        Row(
                            Modifier.fillMaxWidth().toggleable(value = pkg in ignored, role = Role.Checkbox) { on ->
                                ignored = if (on) ignored + pkg else ignored - pkg
                                prefs.briefIgnoredApps = ignored
                                refreshWidgets(context)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = pkg in ignored, onCheckedChange = null, modifier = Modifier.padding(vertical = 12.dp))
                            Text(label, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        },
    )
}
