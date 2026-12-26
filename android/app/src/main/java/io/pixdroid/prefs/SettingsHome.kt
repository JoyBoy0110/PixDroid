package io.pixdroid.prefs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R as LucideR
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.core.ui.component.GlassCard
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.component.SettingsGroup
import io.pixdroid.core.ui.component.SettingsRow
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import org.koin.compose.koinInject

/** The first Preferences page: what Pix is doing now, then every subject one tap away, showing what is set. */
@Composable
internal fun SettingsHome(
    prefs: PixPrefs,
    developer: Boolean,
    onOpenSection: (String) -> Unit,
    onOpenBrief: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenModes: () -> Unit,
    onOpenRatings: () -> Unit,
    onOpenRoutines: () -> Unit,
    onOpenTranslate: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenPermissions: () -> Unit,
) {
    val context = LocalContext.current
    val api: ConfigApiClient = koinInject()
    var model by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // Blank until the backend answers, and stays blank if it can't: the row still opens the models.
        runCatching { api.getModels() }.onSuccess { o -> model = parseModels(o).first.firstOrNull { it.active }?.model }
    }
    // Read on every visit, so returning from a settings page shows the new state.
    val missing = remember { setupItems().filterNot { it.granted(context) } }
    val reminders = remember { io.pixdroid.reminders.Reminders.all(context).size }
    val wake = if (prefs.wakeEnabled) {
        prefs.wakeNames.firstOrNull()?.let { "“${"${prefs.wakePrefix} $it".trim()}”" }
    } else null
    val personality = prefs.allPersonalities().firstOrNull { it.id == prefs.personalityId }?.name.orEmpty()

    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PixMascot(size = 64.dp, animated = false)
            Column(Modifier.weight(1f)) {
                Text(wake?.let { "Listening for $it" } ?: "Wake-up is off", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                model?.let { Text("Answering with $it", color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (missing.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (missing.size == 1) "${missing[0].title} is off" else "${missing.size} permissions are off",
                    color = Color(0xFFFFC04D), modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenPermissions) { Text("Allow") }
            }
        }
        Button(onClick = onOpenBrief, modifier = Modifier.fillMaxWidth()) { Text("Open today’s brief") }
    }

    val cyan = Color(0xFF4FD6F7); val pink = Color(0xFFFF8FC2); val gold = Color(0xFFFFC04D); val green = Color(0xFF5FE3A1)
    SettingsGroup("Pix") {
        SettingsRow(LucideR.drawable.lucide_ic_cpu, cyan, "AI models", model ?: "Chat, writing and pictures") { onOpenModels() }
        SettingsRow(LucideR.drawable.lucide_ic_volume_2, cyan, "Voice", "Engine, voice, speed and pitch", divider = true) { onOpenVoice() }
        SettingsRow(LucideR.drawable.lucide_ic_smile, cyan, "Personality", personality, divider = true) { onOpenSection("personality") }
        SettingsRow(LucideR.drawable.lucide_ic_brain, cyan, "Memory", "What Pix remembers about you", divider = true) { onOpenMemory() }
        SettingsRow(LucideR.drawable.lucide_ic_layers, cyan, "Assistant modes", "Driving, workout or your own", divider = true) { onOpenModes() }
        SettingsRow(LucideR.drawable.lucide_ic_thumbs_up, cyan, "Ratings", "Answers you rated", divider = true) { onOpenRatings() }
    }
    SettingsGroup("Calling Pix") {
        SettingsRow(LucideR.drawable.lucide_ic_audio_lines, pink, "Wake-up", wake?.let { "On, $it" } ?: "Off") { onOpenSection("wake") }
        SettingsRow(
            LucideR.drawable.lucide_ic_panel_bottom, pink, "Pop-up and side key",
            (if (prefs.overlayStyle == "character") "Pixel character" else "Chat panel") + ", " +
                when (prefs.overlaySpeak) { "always" -> "always reads aloud"; "never" -> "never reads aloud"; else -> "reads after I speak" },
            divider = true,
        ) { onOpenSection("popup") }
    }
    SettingsGroup("What Pix does") {
        SettingsRow(LucideR.drawable.lucide_ic_sunrise, gold, "Daily brief", if (prefs.briefPopupOn) "Pop-up from ${prefs.briefPopupTime}" else "Page, widget and daily message") { onOpenSection("brief") }
        SettingsRow(LucideR.drawable.lucide_ic_bell, gold, "Reminders", if (reminders == 0) "None waiting" else "$reminders waiting", divider = true) { onOpenSection("reminders") }
        SettingsRow(LucideR.drawable.lucide_ic_repeat, gold, "Routines", "Saved steps by phrase or time", divider = true) { onOpenRoutines() }
        SettingsRow(LucideR.drawable.lucide_ic_mail, gold, "Email to calendar", if (prefs.mailEvents) "On" else "Off", divider = true) { onOpenSection("mail") }
        SettingsRow(LucideR.drawable.lucide_ic_languages, gold, "Translate", "Speak or paste, both directions", divider = true) { onOpenTranslate() }
        SettingsRow(LucideR.drawable.lucide_ic_wrench, gold, "Tools", "What Pix is allowed to do", divider = true) { onOpenTools() }
    }
    SettingsGroup("Phone and app") {
        SettingsRow(LucideR.drawable.lucide_ic_user, green, "You and accounts", "Your name, Google account, email") { onOpenSection("accounts") }
        SettingsRow(LucideR.drawable.lucide_ic_shield, green, "Permissions", if (missing.isEmpty()) "All allowed" else "${missing.size} missing", divider = true) { onOpenPermissions() }
        SettingsRow(LucideR.drawable.lucide_ic_calendar, green, "Calendar, apps and storage", prefs.defaultCalendarName?.let { "Events go to $it" } ?: "Asks which calendar", divider = true) { onOpenSection("defaults") }
        SettingsRow(LucideR.drawable.lucide_ic_palette, green, "Look", "Design, theme and character", divider = true) { onOpenSection("display") }
        SettingsRow(
            LucideR.drawable.lucide_ic_bug, Color(0xFFC9D6F5), if (developer) "Developer options" else "App updates",
            if (developer) "Self-test, logs, updates" else "Check for a new version", divider = true,
        ) { onOpenSection("developer") }
    }
}
