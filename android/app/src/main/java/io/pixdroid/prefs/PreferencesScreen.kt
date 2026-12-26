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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import io.pixdroid.core.ui.component.ChoiceRow
import io.pixdroid.core.ui.component.PlainRow
import io.pixdroid.core.ui.component.SwitchRow
import androidx.compose.material3.MaterialTheme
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
import io.pixdroid.core.ui.component.PixScreen
import io.pixdroid.core.ui.component.SettingsGroup
import com.composables.icons.lucide.R as LucideR
import io.pixdroid.core.ui.theme.TextPrimary
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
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

    var quiet by remember { mutableStateOf(prefs.wakeNoNotification) }
    var prefix by remember { mutableStateOf(prefs.wakePrefix) }
    var asking by remember { mutableStateOf<String?>(null) }
    var mailOn by remember { mutableStateOf(prefs.mailEvents) }
    var mailResult by remember { mutableStateOf<String?>(null) }
    var mailBusy by remember { mutableStateOf(false) }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            mailBusy = true; mailResult = "Reading the picture…"
            scope.launch { mailResult = io.pixdroid.assistant.MailEvents.fromImage(context, uri); mailBusy = false }
        }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            mailBusy = true; mailResult = "Reading the file…"
            scope.launch { mailResult = io.pixdroid.assistant.MailEvents.fromFile(context, uri); mailBusy = false }
        }
    }

    val title = when (section) {
        "display" -> "Look"; "personality" -> "Personality"; "wake" -> "Wake-up"; "languages" -> "Offline languages"
        "popup" -> "Pop-up and side key"; "brief" -> "Daily brief"; "reminders" -> "Reminders"; "mail" -> "Email to calendar"
        "defaults" -> "Calendar, apps and storage"; "accounts" -> "You and accounts"
        "developer" -> if (developer) "Developer options" else "App updates"
        else -> "Preferences"
    }

    PixScreen(title = title, onBack = onBack) {
        message?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }

        when (section) {
            null -> SettingsHome(
                prefs, developer, onOpenSection, onOpenBrief, onOpenModels, onOpenVoice, onOpenMemory,
                onOpenModes, onOpenRatings, onOpenRoutines, onOpenTranslate, onOpenTools, onOpenPermissions,
            )

            "display" -> {
                DesignCard(prefs)
                ThemeCard(prefs)
                CharacterCard(prefs)
            }

            "personality" -> {
                SettingsGroup {
                    personas.forEachIndexed { i, p ->
                        PlainRow(p.name, p.text.take(90), divider = i > 0, onClick = { personaId = p.id; prefs.personalityId = p.id }) {
                            if (!p.builtIn) TextButton(onClick = {
                                prefs.customPersonalities = prefs.customPersonalities.filter { it.id != p.id }
                                personas = prefs.allPersonalities()
                                if (personaId == p.id) { personaId = personas.first().id; prefs.personalityId = personaId }
                            }) { Text("Delete") }
                            androidx.compose.material3.RadioButton(selected = personaId == p.id, onClick = {
                                personaId = p.id; prefs.personalityId = p.id
                            })
                        }
                    }
                    PlainRow("Add a personality", "Say how it should behave", onClick = { asking = "persona" })
                }
                Note("How Pix talks to you. A change applies from the next message.")
            }

            "wake" -> {
                SettingsGroup {
                    SwitchRow(
                        "Listen for my names",
                        names.firstOrNull()?.let { "Say “${"${prefix.trim()} $it".trim()}”" } ?: "Add a name first",
                        wakeOn, divider = false,
                    ) { on ->
                        if (on && !hasMic()) message = "Grant microphone access first (tap Record on a name)."
                        else {
                            wakeOn = on; prefs.wakeEnabled = on
                            if (on) WakeWordService.start(context) else WakeWordService.stop(context)
                        }
                    }
                }
                SettingsGroup("Names") {
                    names.forEachIndexed { i, n ->
                        val count = remember(sampleTick, n) { VoiceSampleRecorder.count(context, n) }
                        PlainRow(n, "$count voice sample${if (count == 1) "" else "s"}", divider = i > 0) {
                            TextButton(enabled = recordingName == null, onClick = {
                                if (hasMic()) record(n) else { pendingRecord = n; micPermission.launch(Manifest.permission.RECORD_AUDIO) }
                            }) { Text(if (recordingName == n) "Recording…" else "Record") }
                            IconButton(onClick = { names = names - n; prefs.wakeNames = names }) {
                                Icon(painterResource(LucideR.drawable.lucide_ic_x), contentDescription = "Remove $n", tint = TextSecondary)
                            }
                        }
                    }
                    PlainRow("Add a name", "Any language", divider = names.isNotEmpty(), onClick = { asking = "name" })
                    PlainRow("Phrase before the name", prefix.ifBlank { "None, say just the name" }, onClick = { asking = "prefix" })
                }
                SettingsGroup("When and how") {
                    ChoiceRow("Listen", listOf("always" to "Always", "screen" to "While screen is on"), wakeWhen, divider = false) { wakeWhen = it; prefs.wakeWhen = it }
                    ChoiceRow("Engine", listOf("auto" to "Auto", "offline" to "Offline"), engine) { engine = it; prefs.wakeEngine = it }
                    PlainRow(
                        "Offline languages",
                        VoskModelManager.LANGUAGES.firstOrNull { it.code == wakeLang && it.code in installedLangs }?.let { "${it.label} in use" } ?: "None downloaded",
                        onClick = { onOpenSection("languages") },
                    )
                }
                Note("Names the offline engine can't hear, Hebrew ones included, use the phone's speech recognizer, which can open the microphone repeatedly.")
                SettingsGroup("Notifications") {
                    SwitchRow("Run without notifications (test)", "Needs PixDroid as the digital assistant", quiet, divider = false) { on ->
                        quiet = on; prefs.wakeNoNotification = on
                        io.pixdroid.backend.api.BackendNotificationPrefs.setWithoutNotification(context, on)
                        if (wakeOn) { WakeWordService.stop(context); WakeWordService.start(context) }
                    }
                    PlainRow("Hide the listening notification", "Opens Android settings", onClick = {
                        WakeWordService.createListeningChannel(context)
                        openChannelSettings(context, WakeWordService.CHANNEL)
                    })
                    PlainRow("Hide the background service notification", "Opens Android settings", onClick = {
                        openChannelSettings(context, "pixdroid_gateway_quiet")
                    })
                }
                // Say so when the switch can't do anything, instead of leaving the notification there silently.
                if (quiet && !WakeWordService.withoutNotification(context)) {
                    Text(
                        "Not working yet: PixDroid isn't running as the digital assistant. Choose another assistant, " +
                            "then PixDroid again (Pop-up and side key, side key).",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (quiet) Note("To test: lock the screen, wait a while, say the name. If nothing answers, switch it off.")
            }

            "languages" -> {
                SettingsGroup {
                    VoskModelManager.LANGUAGES.forEachIndexed { i, lang ->
                        val installed = lang.code in installedLangs
                        val busy = downloading == lang.code
                        PlainRow(
                            lang.label,
                            "${lang.sizeMb} MB" + (if (busy) ", $modelProgress%" else "") + (if (installed && wakeLang == lang.code) ", in use" else ""),
                            divider = i > 0,
                        ) {
                            if (installed) {
                                if (wakeLang != lang.code) TextButton(onClick = { wakeLang = lang.code; prefs.wakeLanguage = lang.code }) { Text("Use") }
                                TextButton(onClick = {
                                    VoskModelManager.delete(context, lang.code)
                                    installedLangs = installedLangs - lang.code
                                }) { Text("Delete") }
                            } else {
                                TextButton(enabled = downloading == null, onClick = {
                                    downloading = lang.code; modelProgress = 0
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { VoskModelManager.download(context, lang.code) { p -> modelProgress = p } }
                                        downloading = null
                                        if (ok) {
                                            installedLangs = installedLangs + lang.code
                                            if (installedLangs.size == 1) { wakeLang = lang.code; prefs.wakeLanguage = lang.code }
                                        } else message = "Download failed. Check your connection and try again."
                                    }
                                }) { Text(if (busy) "Downloading…" else "Download") }
                            }
                        }
                    }
                }
                Note("Downloaded languages recognize wake-up names on the phone. Hebrew isn't available from this engine; install the Hebrew pack in the Google app (Settings → Voice → Offline speech recognition).")
            }

            "popup" -> {
                SettingsGroup("Look") {
                    ChoiceRow("When Pix opens", listOf("chat" to "Chat panel", "character" to "Pixel character"), ovStyle, divider = false) { ovStyle = it; prefs.overlayStyle = it }
                }
                SettingsGroup("Talking") {
                    ChoiceRow("Microphone", listOf("auto" to "Auto", "tap" to "Tap", "listen" to "Keep listening"), ovMic, divider = false) { ovMic = it; prefs.overlayMic = it }
                    ChoiceRow("Read answers aloud", listOf("voice" to "After I speak", "always" to "Always", "never" to "Never"), ovSpeak) { ovSpeak = it; prefs.overlaySpeak = it }
                }
                Note("The chat panel has a text box and shows the whole answer. Auto means the panel waits for a tap on the mic and the character keeps listening.")
                SettingsGroup("Ways to open it") {
                    val isAssistant = remember { setupItems().first { it.id == "assistant" }.granted(context) }
                    PlainRow("Side key", if (isAssistant) "PixDroid is your default assistant" else "Open assistant settings", divider = false, onClick = {
                        runCatching {
                            context.startActivity(Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    })
                    PlainRow("Quick Settings tile", "Add “Ask Pix” in the Quick Settings editor")
                    PlainRow("Wake-up words", if (wakeOn) "On" else "Off", onClick = { onOpenSection("wake") })
                }
                Note("For the side key, pick PixDroid under Default digital assistant app. On Samsung you can also set Side key → Press and hold → Open app.")
            }

            "brief" -> {
                Button(onClick = onOpenBrief, modifier = Modifier.fillMaxWidth()) { Text("Open today’s brief") }
                BriefCard(prefs)
                ReviewCard(onShowReview = onShowReview)
            }

            "reminders" -> {
                var items by remember { mutableStateOf(io.pixdroid.reminders.Reminders.all(context)) }
                SettingsGroup("Waiting") {
                    if (items.isEmpty()) PlainRow("No reminders waiting", "Say “remind me to call mom at 5”", divider = false)
                    items.forEachIndexed { i, r ->
                        PlainRow(io.pixdroid.reminders.Reminders.describe(r), divider = i > 0) {
                            TextButton(onClick = {
                                io.pixdroid.reminders.ReminderScheduler.cancel(context, r.id)
                                io.pixdroid.reminders.Reminders.remove(context, r.id)
                                items = io.pixdroid.reminders.Reminders.all(context)
                            }) { Text("Delete") }
                        }
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 31 && !io.pixdroid.reminders.ReminderScheduler.canScheduleExact(context)) {
                        PlainRow("Allow exact time", "Until then reminders fire at an approximate time", onClick = {
                            context.startActivity(
                                Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        })
                    }
                }
                ReminderAlertCard(prefs)
            }

            "mail" -> {
                SettingsGroup {
                    SwitchRow("Add events from new mail", "Tickets, bookings, appointments and invitations", mailOn, divider = false) { mailOn = it; prefs.mailEvents = it }
                }
                SettingsGroup("Try it") {
                    PlainRow("Test with a sample email", "Adds “a meeting tomorrow at 5 pm”", divider = false, onClick = {
                        if (!mailBusy) { mailBusy = true; mailResult = "Testing…"; scope.launch { mailResult = io.pixdroid.assistant.MailEvents.test(context); mailBusy = false } }
                    })
                    PlainRow("Check my mailbox now", "Needs a saved mail account", onClick = {
                        if (!mailBusy) {
                            mailBusy = true; mailResult = "Checking your mailbox…"
                            scope.launch {
                                mailResult = io.pixdroid.assistant.MailEvents.scanMailbox(context) ?: "Add your mail account first (You and accounts)."
                                mailBusy = false
                            }
                        }
                    })
                    PlainRow("Read a picture", "Ticket or screenshot", onClick = { if (!mailBusy) pickPicture.launch("image/*") })
                    PlainRow("Read a file", "PDF, Word, text or invite", onClick = { if (!mailBusy) pickFile.launch("*/*") })
                }
                mailResult?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
                Note("With a mail account saved under You and accounts, Pix reads the whole mail and its attachments; without one, only the notification text. Needs notification access and calendar permission. Mail content is sent to your AI model, and pictures need a vision model. You can also share a picture or file to PixDroid.")
            }

            "defaults" -> {
                SettingsGroup("Calendar") {
                    PlainRow("Default calendar", calName ?: "I'll ask which one each time", divider = false, onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
                            == PackageManager.PERMISSION_GRANTED) loadCalendars()
                        else calPermission.launch(Manifest.permission.READ_CALENDAR)
                    })
                    if (calName != null) PlainRow("Ask me each time", "Clears the default", onClick = {
                        prefs.defaultCalendarId = null; prefs.defaultCalendarName = null; calName = null
                    })
                    PlainRow("Calendars PixDroid can use", if (blockedCals.isEmpty()) "All" else "${blockedCals.size} left out", onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
                            == PackageManager.PERMISSION_GRANTED) allowList = PixPrefs.calendars(context)
                        else allowPermission.launch(Manifest.permission.READ_CALENDAR)
                    })
                }
                SettingsGroup("Default apps") {
                    @Composable
                    fun row(label: String, pkg: String?, probe: Intent, divider: Boolean = true) {
                        val app = pkg?.let { p ->
                            runCatching {
                                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(p, 0)).toString()
                            }.getOrDefault(p)
                        } ?: if (label == "Notes") "PixDroid's own notes" else "System default"
                        PlainRow(label, app, divider, onClick = { appPicker = label to candidates(context, probe) })
                    }
                    row("Alarms & timers", alarmPkg, Intent(AlarmClock.ACTION_SHOW_ALARMS), divider = false)
                    row("Navigation & maps", navPkg, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=cafe")))
                    row("Music", musicPkg, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH))
                    row("Notes", notesPkg, Intent(Intent.ACTION_SEND).setType("text/plain"))
                }
                SettingsGroup("Storage") {
                    PlainRow("Storage folder", folder, divider = false, onClick = { folderPicker.launch(null) })
                    if (prefs.storageTreeUri != null) PlainRow("Use the default folder", onClick = {
                        prefs.storageTreeUri = null; folder = PixStorage.describe(context)
                    })
                }
                Note("Wake-up voice samples and memory exports are saved in the folder. With Google Drive chosen under You and accounts, samples move to Drive.")
            }

            "accounts" -> {
                if (io.pixdroid.BuildConfig.FLAVOR == "embedded") GoogleCard() else AccountCard()
                var otherMail by remember { mutableStateOf(false) }
                if (otherMail) EmailCard() else TextButton(onClick = { otherMail = true }) { Text("Use a mail address that isn't Google") }
            }

            "developer" -> {
                UpdateCard()
                if (developer) SettingsGroup {
                    PlainRow("Gateway connection", "Backend address and key", divider = false, onClick = onOpenAppSettings)
                    PlainRow("Run self-test", "Checks what works on this phone", onClick = { DebugNav.startTab = "selftest"; onOpenDebug() })
                    PlainRow("Debug logs", "What was offered, called and failed", onClick = onOpenDebug)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    when (asking) {
        "persona" -> TextDialog("New personality", "Name", second = "How should it behave?", onDismiss = { asking = null }) { name, text ->
            val id = "custom_" + System.currentTimeMillis()
            prefs.customPersonalities = prefs.customPersonalities + Personality(id, name, text)
            personas = prefs.allPersonalities(); personaId = id; prefs.personalityId = id
        }
        "name" -> TextDialog("Add a name", "Name, in any language", onDismiss = { asking = null }) { name, _ ->
            names = (names + name).distinct(); prefs.wakeNames = names
        }
        "prefix" -> TextDialog("Phrase before the name", "For example Hey", initial = prefix, allowBlank = true, max = 20, onDismiss = { asking = null }) { value, _ ->
            prefix = value; prefs.wakePrefix = value
        }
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

/** One or two quiet lines under a group. */
@Composable
private fun Note(text: String) {
    Text(text, color = TextTertiary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 8.dp))
}

/** Only Android's own settings may switch a running service's notification off. */
private fun openChannelSettings(context: android.content.Context, channel: String) {
    context.startActivity(
        android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, channel)
    )
}
