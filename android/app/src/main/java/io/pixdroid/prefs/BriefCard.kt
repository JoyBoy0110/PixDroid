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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.widget.refreshWidgets

/** Which cards the daily brief shows, and the once-a-day pop-up when the phone is unlocked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BriefCard(prefs: PixPrefs) {
    val context = LocalContext.current
    var cards by remember { mutableStateOf(prefs.briefCards) }
    var parts by remember { mutableStateOf(prefs.briefWeatherParts) }
    var popup by remember { mutableStateOf(prefs.briefPopupOn) }
    var time by remember { mutableStateOf(prefs.briefPopupTime) }
    GlassCard("Daily brief") {
        Text("Choose what the Brief page, the widget and the pop-up show.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BRIEF_CARDS.forEach { (id, label) ->
                FilterChip(selected = id in cards, onClick = {
                    cards = if (id in cards) cards - id else cards + id
                    prefs.briefCards = cards
                    refreshWidgets(context)
                }, label = { Text(label) })
            }
        }
        if ("weather" in cards) {
            Text("What the weather card shows", color = TextPrimary)
            Text("Pick the parts you want, like the Samsung weather app. Air quality, pollen and moon times come from two extra free services and only load when switched on.",
                color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                io.pixdroid.brief.WEATHER_PARTS.forEach { (id, label) ->
                    FilterChip(selected = id in parts, onClick = {
                        parts = if (id in parts) parts - id else parts + id
                        prefs.briefWeatherParts = parts
                        refreshWidgets(context)
                    }, label = { Text(label) })
                }
            }
        }
        IgnoredApps(prefs)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Pop-up when I unlock my phone", color = TextPrimary, modifier = Modifier.weight(1f))
            Switch(checked = popup, onCheckedChange = {
                popup = it; prefs.briefPopupOn = it
                if (it && !Settings.canDrawOverlays(context)) {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("From: $time", color = TextPrimary)
            OutlinedButton(onClick = {
                val (h, m) = time.split(":").map { it.toInt() }
                TimePickerDialog(context, { _, hh, mm -> time = "%02d:%02d".format(hh, mm); prefs.briefPopupTime = time }, h, m, true).show()
            }) { Text("Change") }
        }
        Text("It shows once a day, the first time you unlock after this hour. Afterwards the brief stays in the app and the widget.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            if (Settings.canDrawOverlays(context)) BriefPopup.show(context, force = true)
            else context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) { Text("Test pop-up now") }
    }
}

/** Picks the apps whose notifications the brief leaves out. */
@Composable
private fun IgnoredApps(prefs: PixPrefs) {
    val context = LocalContext.current
    var ignored by remember { mutableStateOf(prefs.briefIgnoredApps) }
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) {
        Text(if (ignored.isEmpty()) "Ignore alerts from apps" else "Ignored apps: ${ignored.size}")
    }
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
