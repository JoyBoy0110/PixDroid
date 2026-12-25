package io.pixdroid.prefs

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
