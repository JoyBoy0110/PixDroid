package io.pixdroid.prefs

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import io.pixdroid.core.ui.component.PixSegmented
import io.pixdroid.core.ui.component.SettingsGroup
import io.pixdroid.core.ui.component.SettingsRow
import androidx.compose.ui.graphics.Color
import com.composables.icons.lucide.R as LucideR
import io.pixdroid.core.ui.theme.TextPrimary
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.wake.VoiceSampleRecorder
import org.koin.compose.koinInject
import io.pixdroid.core.data.local.AppDatabase
import io.pixdroid.account.DriveSync
import io.pixdroid.wake.VoskModelManager
import io.pixdroid.wake.WakeWordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AppChoice(val label: String, val pkg: String)

private fun candidates(context: Context, probe: Intent): List<AppChoice> {
    val pm = context.packageManager
    val probes = mutableListOf(probe)
    if (probe.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
        // Music apps such as Apple Music do not handle "play from search", so also list every music app.
        probes += Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC)
    }
    val found = probes.flatMap { pm.queryIntentActivities(it, 0) }
        .map { AppChoice(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
    val extra = if (probe.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
        listOf("com.apple.android.music", "com.spotify.music", "com.google.android.apps.youtube.music")
            .filter { pm.getLaunchIntentForPackage(it) != null }
            .map { pkg -> AppChoice(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(), pkg) }
    } else emptyList()
    var all = (found + extra).distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
    if (probe.action == Intent.ACTION_SEND) {
        // Sharing text reaches hundreds of apps; show the ones that look like notes apps, or everything if none do.
        val noteLike = Regex("note|keep|memo|obsidian|joplin|bear|notion|simplenote|journal|diary|todo|task|ink|docs", RegexOption.IGNORE_CASE)
        val onlyNotes = all.filter { noteLike.containsMatchIn(it.label) || noteLike.containsMatchIn(it.pkg) }
        if (onlyNotes.isNotEmpty()) all = onlyNotes
    }
    return all
}

@Composable
fun PreferencesScreen(
    onBack: () -> Unit,
    section: String? = null,
    onOpenSection: (String) -> Unit = {},
    onOpenBrief: () -> Unit = {},
    onOpenMemory: () -> Unit,
    onOpenRatings: () -> Unit = {},
    onOpenDebug: () -> Unit = {},
    onOpenTools: () -> Unit = {},
    onOpenTranslate: () -> Unit = {},
    onOpenRoutines: () -> Unit = {},
    onOpenModels: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenModes: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onShowReview: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { PixPrefs.from(context) }
    val scope = rememberCoroutineScope()
    val db: AppDatabase = koinInject()

    var calName by remember { mutableStateOf(prefs.defaultCalendarName) }
    var alarmPkg by remember { mutableStateOf(prefs.alarmPackage) }
    var notesPkg by remember { mutableStateOf(prefs.notesPackage) }
    var navPkg by remember { mutableStateOf(prefs.navigationPackage) }
    var musicPkg by remember { mutableStateOf(prefs.musicPackage) }
    var folder by remember { mutableStateOf(PixStorage.describe(context)) }
    var wakeOn by remember { mutableStateOf(prefs.wakeEnabled) }
    var names by remember { mutableStateOf(prefs.wakeNames) }
    var engine by remember { mutableStateOf(prefs.wakeEngine) }
    var wakeWhen by remember { mutableStateOf(prefs.wakeWhen) }
    var ovStyle by remember { mutableStateOf(prefs.overlayStyle) }
    var ovMic by remember { mutableStateOf(prefs.overlayMic) }
    var ovSpeak by remember { mutableStateOf(prefs.overlaySpeak) }
    var newName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var calendars by remember { mutableStateOf<List<DeviceCalendar>?>(null) }
    var appPicker by remember { mutableStateOf<Pair<String, List<AppChoice>>?>(null) }
    var installedLangs by remember {
        mutableStateOf(VoskModelManager.LANGUAGES.map { it.code }.filter { VoskModelManager.isInstalled(context, it) }.toSet())
    }
    var wakeLang by remember { mutableStateOf(prefs.wakeLanguage) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var modelProgress by remember { mutableIntStateOf(0) }
    var personas by remember { mutableStateOf(prefs.allPersonalities()) }
    var personaId by remember { mutableStateOf(prefs.personalityId) }
    var newPersonaName by remember { mutableStateOf("") }
    var newPersonaText by remember { mutableStateOf("") }
    var recordingName by remember { mutableStateOf<String?>(null) }
    var sampleTick by remember { mutableIntStateOf(0) }

    var allowList by remember { mutableStateOf<List<DeviceCalendar>?>(null) }
    var blockedCals by remember { mutableStateOf(prefs.blockedCalendarIds) }
    val allowPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) allowList = PixPrefs.calendars(context) else message = "Calendar permission is needed to list calendars."
    }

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
            if (result.isSuccess && prefs.saveToDrive) {
                runCatching { DriveSync.sync(context, db) }
                    .onFailure { message = "Saved on this phone, not yet in Drive: ${it.message}" }
                sampleTick++
            }
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pendingRecord?.let { record(it) } else message = "Microphone permission is needed."
        pendingRecord = null
    }

    fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

    // The Termux build has no Google sign-in and needs the gateway address, so it stays open there.
    val developer = remember {
        io.pixdroid.BuildConfig.FLAVOR != "embedded" || io.pixdroid.account.isOwner(io.pixdroid.account.UserSpace.of(context).email())
    }

    PixScreen(title = when (section) { "display" -> "Display"; "chat" -> "Chat"; "assistant" -> "Assistant"; "voice" -> "Voice and wake-up"; "features" -> "Features"; "defaults" -> "Defaults and storage"; "accounts" -> "You and accounts"; "permissions" -> "Permissions"; "developer" -> if (developer) "Developer options" else "App updates"; else -> "Preferences" }, onBack = onBack) {
        message?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }

        if (section == null) {
            val gold = Color(0xFFFFC04D); val cyan = Color(0xFF4FD6F7); val green = Color(0xFF5FE3A1); val violet = Color(0xFFB09CFF)
            SettingsGroup {
                SettingsRow(LucideR.drawable.lucide_ic_sunrise, gold, "Daily brief", "Weather, schedule, alarm and recap in one page") { onOpenBrief() }
            }
            SettingsGroup {
                SettingsRow(LucideR.drawable.lucide_ic_sparkles, cyan, "Assistant", "General and vision models, voice, personality, memory, wake-up") { onOpenSection("assistant") }
                SettingsRow(LucideR.drawable.lucide_ic_message_circle, cyan, "Chat", "Assistant overlay, replies read aloud, ratings", divider = true) { onOpenSection("chat") }
                SettingsRow(LucideR.drawable.lucide_ic_palette, cyan, "Display", "Theme, colors, accent and the Pixel character", divider = true) { onOpenSection("display") }
            }
            SettingsGroup {
                SettingsRow(LucideR.drawable.lucide_ic_zap, green, "Features", "Tools, translate, reminders, routines, email to calendar") { onOpenSection("features") }
                SettingsRow(LucideR.drawable.lucide_ic_folder, green, "Defaults and storage", "Calendar, default apps, storage folder", divider = true) { onOpenSection("defaults") }
            }
            SettingsGroup {
                SettingsRow(LucideR.drawable.lucide_ic_user, violet, "You and accounts", "Your name, Google account, email") { onOpenSection("accounts") }
                SettingsRow(LucideR.drawable.lucide_ic_shield, violet, "Permissions", "What PixDroid may do, default assistant, assistant button", divider = true) { onOpenSection("permissions") }
                SettingsRow(LucideR.drawable.lucide_ic_wrench, Color(0xFFC9D6F5), if (developer) "Developer options" else "App updates", if (developer) "Self-test, debug log, app updates" else "Check for a new version", divider = true) { onOpenSection("developer") }
            }
        }

        if (section == "display") {
        DesignCard(prefs)
        ThemeCard(prefs)
        CharacterCard(prefs)
        }

        if (section == "chat") {
        GlassCard("Assistant overlay") {
            Text("Look", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            PixSegmented(listOf("chat" to "Chat panel", "character" to "Pixel character"), ovStyle) { ovStyle = it; prefs.overlayStyle = it }
            Text("Microphone", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            PixSegmented(listOf("auto" to "Auto", "tap" to "Tap to talk", "listen" to "Keep listening"), ovMic) { ovMic = it; prefs.overlayMic = it }
            Text("Read answers aloud", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            PixSegmented(listOf("voice" to "After I speak", "always" to "Always", "never" to "Never"), ovSpeak) { ovSpeak = it; prefs.overlaySpeak = it }
            Text(
                "The chat panel has a text box and shows the whole answer; only the first sentences are read aloud. " +
                    "Auto means the panel waits for a tap on the mic and the character keeps listening. " +
                    "You can also open it without the wake word: hold the side key (if Pix is your default assistant) " +
                    "or add the “Ask Pix” tile to Quick Settings.",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall,
            )
        }

        GlassCard("Ratings") {
            Text("See every answer you rated and build one summary prompt of the bad ones.", color = TextPrimary)
            Button(onClick = onOpenRatings) { Text("Open ratings") }
        }

        ReviewCard(onShowReview = onShowReview)
        }

        if (section == "assistant") {
        SettingsGroup {
            SettingsRow(LucideR.drawable.lucide_ic_cpu, Color(0xFF4FD6F7), "AI models", "Chat, writing and pictures") { onOpenModels() }
            SettingsRow(LucideR.drawable.lucide_ic_volume_2, Color(0xFFFF8FC2), "Voice", "Engine, voice, speed and pitch", divider = true) { onOpenVoice() }
            SettingsRow(LucideR.drawable.lucide_ic_layers, Color(0xFFFF8FC2), "Assistant modes", "Driving, workout or your own", divider = true) { onOpenModes() }
            SettingsRow(LucideR.drawable.lucide_ic_brain, Color(0xFFB09CFF), "Memory", "See, edit and export", divider = true) { onOpenMemory() }
        }

        GlassCard("Personality") {
            Text("How PixDroid talks to you. Switch any time; it applies to the next message.", color = TextTertiary,
                style = MaterialTheme.typography.bodySmall)
            personas.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().clickable { personaId = p.id; prefs.personalityId = p.id }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.RadioButton(selected = personaId == p.id, onClick = {
                        personaId = p.id; prefs.personalityId = p.id
                    })
                    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                        Text(p.name, color = TextPrimary)
                        Text(p.text, color = TextTertiary, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                    }
                    if (!p.builtIn) TextButton(onClick = {
                        prefs.customPersonalities = prefs.customPersonalities.filter { it.id != p.id }
                        personas = prefs.allPersonalities()
                        if (personaId == p.id) { personaId = personas.first().id; prefs.personalityId = personaId }
                    }) { Text("Delete") }
                }
            }
            OutlinedTextField(
                value = newPersonaName, onValueChange = { newPersonaName = it }, singleLine = true,
                label = { Text("New personality name") }, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = newPersonaText, onValueChange = { newPersonaText = it.take(1200) },
                label = { Text("How should it behave? (e.g. 'Answer in Hebrew, short and sarcastic')") },
                modifier = Modifier.fillMaxWidth(), minLines = 2,
            )
            Button(enabled = newPersonaName.isNotBlank() && newPersonaText.isNotBlank(), onClick = {
                val id = "custom_" + System.currentTimeMillis()
                prefs.customPersonalities = prefs.customPersonalities + Personality(id, newPersonaName.trim(), newPersonaText.trim())
                personas = prefs.allPersonalities(); personaId = id; prefs.personalityId = id
                newPersonaName = ""; newPersonaText = ""
            }) { Text("Add personality") }
        }
        }

        if (section == "assistant") {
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
            var prefix by remember { mutableStateOf(prefs.wakePrefix) }
            OutlinedTextField(
                value = prefix, onValueChange = { prefix = it.take(20); prefs.wakePrefix = prefix }, singleLine = true,
                label = { Text("Phrase before the name (e.g. Hey)") }, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(if (prefix.isBlank()) "Say just the name." else "Say: “${prefix.trim()} ${names.firstOrNull() ?: "name"}”") },
            )
            Text("Listen for the wake word", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            PixSegmented(listOf("always" to "Always", "screen" to "Only while the screen is on"), wakeWhen) { wakeWhen = it; prefs.wakeWhen = it }
            Text("Engine", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            PixSegmented(listOf("auto" to "Auto", "offline" to "Offline"), engine) { engine = it; prefs.wakeEngine = it }
            Text(
                "Both use the silent offline model for your language (downloaded automatically, below). Hebrew and other " +
                    "unsupported names have to use the phone's speech recognizer, which can open the microphone repeatedly.",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall,
            )
            var quiet by remember { mutableStateOf(prefs.wakeNoNotification) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Run without notifications (test)", color = TextPrimary, modifier = Modifier.weight(1f))
                Switch(checked = quiet, onCheckedChange = { on ->
                    quiet = on; prefs.wakeNoNotification = on
                    io.pixdroid.backend.api.BackendNotificationPrefs.setWithoutNotification(context, on)
                    if (wakeOn) { WakeWordService.stop(context); WakeWordService.start(context) }
                })
            }
            // Say so when the switch can't do anything, instead of leaving the notification there silently.
            if (quiet && !WakeWordService.withoutNotification(context)) {
                Text(
                    "Not working yet: PixDroid isn't running as the digital assistant. Choose another assistant, " +
                        "then PixDroid again (Permissions, default assistant).",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                "Works only while PixDroid is the phone's digital assistant; otherwise the notifications stay. " +
                    "To test: lock the screen, wait a while, say the name. If nothing answers, switch this off.",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = {
                WakeWordService.createListeningChannel(context)
                openChannelSettings(context, WakeWordService.CHANNEL)
            }) { Text("Hide the listening notification") }
            TextButton(onClick = { openChannelSettings(context, "pixdroid_gateway_quiet") }) { Text("Hide the background service notification") }
        }

        GlassCard("Offline languages") {
            Text(
                "Download a language to recognize wake-up names fully on-device. The selected one is used for " +
                    "wake-up listening. Hebrew isn't available offline from this engine; for Hebrew, install the " +
                    "Hebrew pack in the Google app (Settings → Voice → Offline speech recognition).",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall,
            )
            VoskModelManager.LANGUAGES.forEach { lang ->
                val installed = installedLangs.contains(lang.code)
                val busy = downloading == lang.code
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "${lang.label}  ·  ${lang.sizeMb} MB" +
                            (if (busy) "  ·  $modelProgress%" else "") +
                            (if (installed && wakeLang == lang.code) "  ·  in use" else ""),
                        color = TextPrimary, modifier = Modifier.weight(1f),
                    )
                    if (installed) {
                        if (wakeLang != lang.code) TextButton(onClick = {
                            wakeLang = lang.code; prefs.wakeLanguage = lang.code
                        }) { Text("Use") }
                        TextButton(onClick = {
                            VoskModelManager.delete(context, lang.code)
                            installedLangs = installedLangs - lang.code
                        }) { Text("Delete") }
                    } else {
                        TextButton(enabled = downloading == null, onClick = {
                            downloading = lang.code; modelProgress = 0
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    VoskModelManager.download(context, lang.code) { p -> modelProgress = p }
                                }
                                downloading = null
                                if (ok) {
                                    installedLangs = installedLangs + lang.code
                                    if (installedLangs.size == 1) { wakeLang = lang.code; prefs.wakeLanguage = lang.code }
                                } else {
                                    message = "Download failed. Check your connection and try again."
                                }
                            }
                        }) { Text(if (busy) "Downloading…" else "Download") }
                    }
                }
            }
        }
        }

        if (section == "features") {
        BriefCard(prefs)
        SettingsGroup { SettingsRow(LucideR.drawable.lucide_ic_wrench, Color(0xFF5FE3A1), "Tools", "Turn abilities on or off") { onOpenTools() } }

        SettingsGroup { SettingsRow(LucideR.drawable.lucide_ic_message_circle, Color(0xFF5FE3A1), "Translate", "Speak or paste, both directions") { onOpenTranslate() } }

        GlassCard("Reminders") {
            var items by remember { mutableStateOf(io.pixdroid.reminders.Reminders.all(context)) }
            Text("Say “remind me to call mom at 5”, “remind me in 20 minutes to take the food out” or “remind me every Friday at 4 to send the report”. A notification appears at the time, with Done and Snooze.", color = TextPrimary)
            if (items.isEmpty()) Text("No reminders waiting.", color = TextSecondary)
            items.forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(io.pixdroid.reminders.Reminders.describe(r), color = TextPrimary, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        io.pixdroid.reminders.ReminderScheduler.cancel(context, r.id)
                        io.pixdroid.reminders.Reminders.remove(context, r.id)
                        items = io.pixdroid.reminders.Reminders.all(context)
                    }) { Text("Delete") }
                }
            }
            if (!io.pixdroid.reminders.ReminderScheduler.canScheduleExact(context)) {
                Text("Android only lets PixDroid fire reminders at an approximate time until you allow “Alarms & reminders”.", color = TextTertiary, style = MaterialTheme.typography.bodySmall)
                if (android.os.Build.VERSION.SDK_INT >= 31) Button(onClick = {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }) { Text("Allow exact time") }
            }
        }

        ReminderAlertCard(prefs)

        SettingsGroup { SettingsRow(LucideR.drawable.lucide_ic_layers, Color(0xFF5FE3A1), "Routines", "Saved steps by phrase or time") { onOpenRoutines() } }

        GlassCard("Email to calendar") {
            var mailOn by remember { mutableStateOf(prefs.mailEvents) }
            Text(
                "When a mail notification arrives, PixDroid opens the whole mail (text, attached documents and pictures) from the mail account you saved under You and accounts, and adds any ticket, booking, appointment or invitation to your calendar. " +
                    "Without a saved account it only reads the notification text. Needs notification access and calendar permission. Mail content is sent to your AI model (pictures need a vision model).",
                color = TextPrimary
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = mailOn, onCheckedChange = { mailOn = it; prefs.mailEvents = it })
                Text(if (mailOn) "On" else "Off", color = TextPrimary)
            }
            var mailResult by remember { mutableStateOf<String?>(null) }
            var mailBusy by remember { mutableStateOf(false) }
            val mailScope = rememberCoroutineScope()
            OutlinedButton(enabled = !mailBusy, onClick = {
                mailBusy = true; mailResult = null
                mailScope.launch {
                    mailResult = io.pixdroid.assistant.MailEvents.test(context)
                    mailBusy = false
                }
            }) { Text(if (mailBusy) "Testing..." else "Test with a sample email") }
            val pickPicture = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
                if (uri != null) {
                    mailBusy = true; mailResult = "Reading the picture…"
                    mailScope.launch {
                        mailResult = io.pixdroid.assistant.MailEvents.fromImage(context, uri)
                        mailBusy = false
                    }
                }
            }
            OutlinedButton(enabled = !mailBusy, onClick = {
                mailBusy = true; mailResult = "Checking your mailbox…"
                mailScope.launch {
                    mailResult = io.pixdroid.assistant.MailEvents.scanMailbox(context) ?: "Add your mail account first (You and accounts > Email)."
                    mailBusy = false
                }
            }) { Text("Check my mailbox now") }
            OutlinedButton(enabled = !mailBusy, onClick = { pickPicture.launch("image/*") }) { Text("Read a picture (ticket, screenshot)") }
            val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
                if (uri != null) {
                    mailBusy = true; mailResult = "Reading the file…"
                    mailScope.launch {
                        mailResult = io.pixdroid.assistant.MailEvents.fromFile(context, uri)
                        mailBusy = false
                    }
                }
            }
            OutlinedButton(enabled = !mailBusy, onClick = { pickFile.launch("*/*") }) { Text("Read a file (PDF, Word, text, invite)") }
            mailResult?.let { Text(it, color = TextTertiary, style = MaterialTheme.typography.bodySmall) }
            Text(
                "You can also share any picture or file (PDF, Word, text, calendar invite) to PixDroid: it reads the event in it and adds it to your calendar. Ask the assistant to go through your mail and it can open full emails and their attachments too. It needs a model that can see images (set a vision model in Assistant > Models if yours cannot).",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall
            )
            Text(
                "The test pretends an email says \"a meeting with me tomorrow at 5 pm\" and adds it to your calendar. " +
                    "Also see Self-test > mail_events for notification access and permissions.",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall
            )
        }
        }

        if (section == "defaults") {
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
            OutlinedButton(onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
                    == PackageManager.PERMISSION_GRANTED) allowList = PixPrefs.calendars(context)
                else allowPermission.launch(Manifest.permission.READ_CALENDAR)
            }) { Text("Calendars PixDroid can use") }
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
                        }.getOrDefault(p) } ?: if (label == "Notes") "PixDroid's own notes" else "System default",
                        color = TextSecondary,
                    )
                }
            }
            row("Alarms & timers", alarmPkg, Intent(AlarmClock.ACTION_SHOW_ALARMS)) { alarmPkg = it }
            row("Navigation & maps", navPkg, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=cafe"))) { navPkg = it }
            row("Music", musicPkg, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)) { musicPkg = it }
            row("Notes", notesPkg, Intent(Intent.ACTION_SEND).setType("text/plain")) { notesPkg = it }
        }

        GlassCard("Storage folder") {
            Text(folder, color = TextPrimary)
            Text("Wake-up voice samples and memory exports are saved here. With Google Drive chosen under You and accounts, samples move to Drive.", color = TextTertiary,
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { folderPicker.launch(null) }) { Text("Pick folder") }
                if (prefs.storageTreeUri != null) OutlinedButton(onClick = {
                    prefs.storageTreeUri = null; folder = PixStorage.describe(context)
                }) { Text("Reset") }
            }
        }
        }

        if (section == "accounts") {
            if (io.pixdroid.BuildConfig.FLAVOR == "embedded") GoogleCard() else AccountCard()
            var otherMail by remember { mutableStateOf(false) }
            if (otherMail) EmailCard() else TextButton(onClick = { otherMail = true }) { Text("Use a mail address that isn't Google") }
        }

        if (section == "permissions") {
        GlassCard("Permissions and setup") {
            Text("Check what PixDroid is allowed to do, set it as the default assistant and turn on all abilities in one place.", color = TextPrimary)
            Button(onClick = onOpenPermissions) { Text("Open setup") }
        }

        GlassCard("Assistant button") {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Text(
                "Make PixDroid your phone's assistant so a side-button long press or a swipe from the corner opens it. " +
                    "Pick PixDroid under Default digital assistant app. On Samsung you can also set Side key → Press and hold → Open app.",
                color = TextPrimary
            )
            Button(onClick = {
                runCatching {
                    ctx.startActivity(Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }) { Text("Open assistant settings") }
        }
        }

        if (section == "developer") {
        UpdateCard()

        if (developer) {
        GlassCard("Daily brief pop-up") {
            Text("Shows the brief over the screen right now, the way it appears once a day. This test does not use up today's pop-up.", color = TextPrimary)
            Button(onClick = { io.pixdroid.brief.BriefPopup.show(context, force = true) }) { Text("Test daily brief overlay") }
        }

        SettingsGroup { SettingsRow(LucideR.drawable.lucide_ic_cpu, Color(0xFFC9D6F5), "Gateway connection", "Backend address and key") { onOpenAppSettings() } }

        GlassCard("Debug") {
            Text("Something not working? See what the assistant was offered, what it called and what failed, then copy or share it.", color = TextPrimary)
            Button(onClick = { DebugNav.startTab = "selftest"; onOpenDebug() }) { Text("Run self-test") }
            OutlinedButton(onClick = onOpenDebug) { Text("Open debug (logs)") }
        }
        }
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
    allowList?.let { list ->
        AlertDialog(
            onDismissRequest = { allowList = null },
            title = { Text("Calendars PixDroid can use") },
            text = {
                androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                    list.forEach { c ->
                        val toggle = {
                            blockedCals = if (c.id in blockedCals) blockedCals - c.id else blockedCals + c.id
                            prefs.blockedCalendarIds = blockedCals
                            if (prefs.defaultCalendarId in blockedCals) {
                                prefs.defaultCalendarId = null; prefs.defaultCalendarName = null; calName = null
                            }
                        }
                        Row(Modifier.fillMaxWidth().clickable { toggle() }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(checked = c.id !in blockedCals, onCheckedChange = { toggle() })
                            Text("${c.name}  (${c.account})")
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { allowList = null }) { Text("Done") } },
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
                    Text(if (label == "Notes") "PixDroid's own notes (text files in your storage folder)" else "System default", modifier = Modifier.fillMaxWidth().clickable {
                        when (label) {
                            "Notes" -> { prefs.notesPackage = null; notesPkg = null }
                            "Alarms & timers" -> { prefs.alarmPackage = null; alarmPkg = null }
                            "Navigation & maps" -> { prefs.navigationPackage = null; navPkg = null }
                            else -> { prefs.musicPackage = null; musicPkg = null }
                        }
                        appPicker = null
                    }.padding(vertical = 10.dp))
                    list.forEach { a ->
                        Text(a.label, modifier = Modifier.fillMaxWidth().clickable {
                            when (label) {
                                "Notes" -> { prefs.notesPackage = a.pkg; notesPkg = a.pkg }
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

/** Only Android's own settings may switch a running service's notification off. */
private fun openChannelSettings(context: android.content.Context, channel: String) {
    context.startActivity(
        android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel)
    )
}
