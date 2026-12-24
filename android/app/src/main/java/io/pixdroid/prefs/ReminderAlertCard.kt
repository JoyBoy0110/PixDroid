package io.pixdroid.prefs

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.reminders.ReminderOverlayService
import io.pixdroid.reminders.ReminderScheduler

/** How the reminder alert looks and sounds: Siri-style glow or one colour, and the sound or song. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ReminderAlertCard(prefs: PixPrefs) {
    val context = LocalContext.current
    var style by remember { mutableStateOf(prefs.reminderStyle) }
    var color by remember { mutableStateOf(prefs.reminderColor) }
    var soundName by remember { mutableStateOf(prefs.reminderSoundName) }

    fun setSound(uri: Uri?, name: String) {
        prefs.reminderSound = uri?.toString() ?: ""
        prefs.reminderSoundName = name
        soundName = name
    }

    // A song from the phone's storage. The permission is kept so it still plays after a reboot.
    val songPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Your song"
            setSound(uri, name)
        }
    }
    // The phone's own alarm sounds (the same list as the Clock app).
    val alarmPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri: Uri? = res.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri == null) setSound(null, "")
            else setSound(uri, RingtoneManager.getRingtone(context, uri)?.getTitle(context) ?: "Alarm sound")
        }
    }

    GlassCard("Reminder alert") {
        Text("Look", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("siri" to "Siri glow", "static" to "Static colour").forEach { (k, label) ->
                FilterChip(selected = style == k, onClick = { style = k; prefs.reminderStyle = k }, label = { Text(label) })
            }
        }
        Text(
            if (style == "siri") "Colour (buttons and title; the glow itself cycles through colours)" else "Colour",
            color = TextSecondary, style = MaterialTheme.typography.labelLarge
        )
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(0xFF4FD1E8, 0xFFFF4D4D, 0xFF3DDC84, 0xFFFFB300, 0xFFB65CFF, 0xFFFF5CA8, 0xFFFFFFFF).forEach { c ->
                val argb = c.toInt()
                androidx.compose.foundation.layout.Box(
                    Modifier.size(36.dp).clip(CircleShape).background(Color(argb))
                        .border(if (color == argb) 3.dp else 1.dp, if (color == argb) TextPrimary else TextSecondary, CircleShape)
                        .clickable { color = argb; prefs.reminderColor = argb }
                )
            }
        }
        Text("Sound", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
        Text(if (soundName.isEmpty()) "Phone's default alarm sound" else soundName, color = TextPrimary)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val current = prefs.reminderSound.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
                alarmPicker.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Reminder sound")
                )
            }) { Text("Alarm sounds") }
            OutlinedButton(onClick = { songPicker.launch(arrayOf("audio/*")) }) { Text("Pick a song") }
            if (soundName.isNotEmpty()) OutlinedButton(onClick = { setSound(null, "") }) { Text("Use default") }
        }
        // Android 14+ can switch off full-screen notifications, and then nothing shows on the lock screen.
        if (android.os.Build.VERSION.SDK_INT >= 34 &&
            !context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
        ) {
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                )
            }) { Text("Allow full-screen alerts") }
        }
        Button(onClick = {
            val shown = ReminderOverlayService.canShow(context) &&
                ReminderOverlayService.start(context, -1L, "This is how a reminder will look")
            if (!shown) ReminderScheduler.show(
                context, io.pixdroid.reminders.Reminder(-1L, "This is how a reminder will look", System.currentTimeMillis(), "none")
            )
        }) { Text("Test the alert") }
        Text(
            "The song plays on a loop at your alarm volume until you press Done or Snooze, and stops by itself after 2 minutes. " +
                "The layout adapts to the screen size and rotation.",
            color = TextSecondary, style = MaterialTheme.typography.bodySmall
        )
    }
}
