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
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.wake.VoiceSampleRecorder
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
    onOpenVisionModels: () -> Unit = {},
    onOpenVoice: () -> Unit = {},
    onOpenModes: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onShowReview: () -> Unit = {}
) {
    val context = LocalContext.current
    val prefs = remember { PixPrefs.from(context) }
    val scope = rememberCoroutineScope()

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

    PixScreen(title = when (section) { "display" -> "Display"; "chat" -> "Chat"; "assistant" -> "Assistant"; "voice" -> "Voice and wake-up"; "features" -> "Features"; "defaults" -> "Defaults and storage"; "accounts" -> "You and accounts"; "permissions" -> "Permissions"; "developer" -> "Developer options"; else -> "Preferences" }, onBack = onBack) {
        message?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }

        if (section == null) {
            MenuRow("Daily brief", icon = "🌅", tint = 0xFFF97316, subtitle = "Weather, schedule, alarm and recap in one page") { onOpenBrief() }
            MenuRow("Display", icon = "🎨", tint = 0xFF8B5CF6, subtitle = "Theme, colors, accent and the Pixel character") { onOpenSection("display") }
            MenuRow("Chat", icon = "💬", tint = 0xFF22D3EE, subtitle = "Assistant overlay, replies read aloud, ratings") { onOpenSection("chat") }
            MenuRow("Assistant", icon = "✨", tint = 0xFFEC4899, subtitle = "General and vision models, voice, personality, memory, wake-up") { onOpenSection("assistant") }
            MenuRow("Features", icon = "⚡", tint = 0xFF3B82F6, subtitle = "Tools, translate, reminders, routines, email to calendar") { onOpenSection("features") }
            MenuRow("Defaults and storage", icon = "📁", tint = 0xFF22C55E, subtitle = "Calendar, default apps, storage folder") { onOpenSection("defaults") }
            MenuRow("You and accounts", icon = "👤", tint = 0xFF14B8A6, subtitle = "Your name, connected accounts, email sending") { onOpenSection("accounts") }
            MenuRow("Permissions", icon = "🔐", tint = 0xFFEF4444, subtitle = "What PixDroid may do, default assistant, assistant button") { onOpenSection("permissions") }
            MenuRow("Developer options", icon = "🛠️", tint = 0xFF64748B, subtitle = "Self-test, debug log, app updates") { onOpenSection("developer") }
        }

        if (section == "display") {
        DesignCard(prefs)
        ThemeCard(prefs)
        CharacterCard(prefs)
        }

        if (section == "chat") {
        GlassCard("Assistant overlay") {
            Text("Look", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("chat" to "Chat panel", "character" to "Pixel character").forEach { (k, label) ->
                    FilterChip(selected = ovStyle == k, onClick = { ovStyle = k; prefs.overlayStyle = k }, label = { Text(label) })
                }
            }
            Text("Microphone", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Auto", "tap" to "Tap to talk", "listen" to "Keep listening").forEach { (k, label) ->
                    FilterChip(selected = ovMic == k, onClick = { ovMic = k; prefs.overlayMic = k }, label = { Text(label) })
                }
            }
            Text("Read answers aloud", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("voice" to "After I speak", "always" to "Always", "never" to "Never").forEach { (k, label) ->
                    FilterChip(selected = ovSpeak == k, onClick = { ovSpeak = k; prefs.overlaySpeak = k }, label = { Text(label) })
                }
            }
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
        GlassCard("General model") {
            Text("The AI models for chatting and everything written. Save several, switch in one tap, and let PixDroid move to the next one by itself when one is rate limited or down.", color = TextPrimary)
            Button(onClick = onOpenModels) { Text("Open general models") }
        }

        GlassCard("Vision model") {
            Text("Separate AI models used only for pictures (tickets, screenshots, pictures in emails). They don't depend on your general models: own list, own order, own automatic swap.", color = TextPrimary)
            Button(onClick = onOpenVisionModels) { Text("Open vision models") }
        }

        GlassCard("Voice") {
            Text("How PixDroid sounds when it reads replies aloud: speech engine, voice, speed and pitch, with a test button.", color = TextPrimary)
            Button(onClick = onOpenVoice) { Text("Open voice settings") }
        }

        GlassCard("Assistant modes") {
            Text("Change how PixDroid behaves while you drive, work out or in any situation you describe. Switch by hand or by rules.", color = TextPrimary)
            Button(onClick = onOpenModes) { Text("Open assistant modes") }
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

        GlassCard("Memory") {
            Text("See, edit and export what PixDroid remembers about you.", color = TextPrimary)
            Button(onClick = onOpenMemory) { Text("Open memory") }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("always" to "Always", "screen" to "Only while the screen is on").forEach { (k, label) ->
                    FilterChip(selected = wakeWhen == k, onClick = { wakeWhen = k; prefs.wakeWhen = k }, label = { Text(label) })
                }
            }
            Text("Engine", color = TextSecondary, style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Auto", "offline" to "Offline").forEach { (k, label) ->
                    FilterChip(selected = engine == k, onClick = { engine = k; prefs.wakeEngine = k },
                        label = { Text(label) })
                }
            }
            Text(
                "Both use the silent offline model for your language (downloaded automatically, below). Hebrew and other " +
                    "unsupported names have to use the phone's speech recognizer, which can open the microphone repeatedly.",
                color = TextTertiary, style = MaterialTheme.typography.bodySmall,
            )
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
        GlassCard("Tools") {
            Text("Turn abilities on or off: contacts, calling, calendar, notifications and more.", color = TextPrimary)
            Button(onClick = onOpenTools) { Text("Open tools") }
        }

        GlassCard("Translate") {
            Text("Speak and hear the translation, or paste text. Works in both directions, Hebrew included.", color = TextPrimary)
            Button(onClick = onOpenTranslate) { Text("Open translate") }
        }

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

        GlassCard("Routines") {
            Text("Say \"good night\" or \"leaving home\" and PixDroid runs the steps you saved. Can also run daily at a set time.", color = TextPrimary)
            Button(onClick = onOpenRoutines) { Text("Open routines") }
        }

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
            Text("Wake-up voice samples and memory exports are saved here.", color = TextTertiary,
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
            AccountCard()
            ConnectedAccountsCard()
            var ownServer by remember { mutableStateOf(false) }
            if (ownServer) EmailCard() else GlassCard("Own mail server (optional)") {
                Text("Email is sent through your linked Google or Microsoft account. Only use this if you want to send from your own SMTP server instead.", color = TextSecondary)
                OutlinedButton(onClick = { ownServer = true }) { Text("Set up") }
            }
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

        GlassCard("Daily brief pop-up") {
            Text("Shows the brief over the screen right now, the way it appears once a day. This test does not use up today's pop-up.", color = TextPrimary)
            Button(onClick = { io.pixdroid.brief.BriefPopup.show(context, force = true) }) { Text("Test daily brief overlay") }
        }

        GlassCard("Gateway connection") {
            Text("How the app reaches the assistant's backend (address and key). Only change this if you run the backend somewhere else.", color = TextPrimary)
            OutlinedButton(onClick = onOpenAppSettings) { Text("Open connection settings") }
        }

        GlassCard("Debug") {
            Text("Something not working? See what the assistant was offered, what it called and what failed, then copy or share it.", color = TextPrimary)
            Button(onClick = { DebugNav.startTab = "selftest"; onOpenDebug() }) { Text("Run self-test") }
            OutlinedButton(onClick = onOpenDebug) { Text("Open debug (logs)") }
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

@Composable
private fun MenuRow(title: String, subtitle: String, icon: String = "", tint: Long = 0xFF22D3EE, onClick: () -> Unit) {
    val style = io.pixdroid.core.ui.theme.LocalDesignStyle.current
    if (style == io.pixdroid.core.ui.theme.DesignStyle.CLASSIC) {
        GlassCard(title) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(subtitle, color = TextSecondary, modifier = Modifier.weight(1f))
                Text("\u203A", color = TextSecondary, style = MaterialTheme.typography.titleLarge)
            }
        }
        return
    }
    // Samsung "AI features" style row: a colour tile with an icon, the title, one quiet line, a chevron.
    GlassCard {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(tint).copy(alpha = 0.95f), androidx.compose.ui.graphics.Color(tint).copy(alpha = 0.6f)))),
                contentAlignment = Alignment.Center,
            ) { Text(icon, fontSize = 22.sp) }
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text(subtitle, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Text("\u203A", color = TextSecondary, style = MaterialTheme.typography.titleLarge)
        }
    }
}
