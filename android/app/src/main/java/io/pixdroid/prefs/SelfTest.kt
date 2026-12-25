package io.pixdroid.prefs

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.pixdroid.AppLog
import io.pixdroid.assistant.DeviceController
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.feature.chat.ReportCheck
import io.pixdroid.wake.VoskModelManager
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import io.pixdroid.google.GoogleAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One thing the assistant depends on. [name] matches the `selftest` field of tests/regressions.json. */
data class Check(val name: String, val ok: Boolean, val detail: String, val fix: String = "")

/**
 * Checks everything that has broken before, in one tap, and prints a block to paste into the chat.
 * Costs no tokens: it only reads phone state and the backend's settings.
 */
object SelfTest {
    suspend fun run(context: Context, api: ConfigApiClient, controller: DeviceController): List<Check> {
        fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        val out = mutableListOf<Check>()

        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        out += Check("version", true, version ?: "unknown")

        val restricted = RestrictedSettings.isRestricted(context)
        out += Check(
            "accessibility", controller.isAvailable,
            when {
                controller.isAvailable -> "service connected"
                restricted -> "service is OFF and Android is BLOCKING it (installed from a file): email/WhatsApp cannot press Send"
                else -> "service is OFF: email/WhatsApp cannot press Send"
            },
            if (restricted) "App info > three dots (top right) > Allow restricted settings, then Settings > Accessibility > PixDroid"
            else "Settings > Accessibility > PixDroid"
        )
        val overlay = Settings.canDrawOverlays(context)
        out += Check("overlay", overlay, if (overlay) "allowed" else "'Display over other apps' is off", "Settings > Apps > PixDroid > Display over other apps")
        val mic = has(Manifest.permission.RECORD_AUDIO)
        out += Check("mic_permission", mic, if (mic) "granted" else "microphone permission missing")
        val micService = mic && has(Manifest.permission.FOREGROUND_SERVICE_MICROPHONE)
        out += Check("mic_service", micService, if (micService) "microphone service allowed (Android may still refuse it from the background; a 'Tap to talk' notification is the fallback)" else "microphone service not allowed")
        val listener = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        out += Check("notification_access", listener, if (listener) "enabled" else "off: 'read notifications' will not work")
        val battery = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true
        out += Check("battery", battery, if (battery) "unrestricted" else "battery optimisation is on: the wake word may be killed", "Settings > Apps > PixDroid > Battery > Unrestricted")

        val notifs = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val exact = io.pixdroid.reminders.ReminderScheduler.canScheduleExact(context)
        out += Check(
            "reminders", notifs && exact,
            when {
                !notifs -> "notifications are OFF: reminders cannot show"
                !exact -> "exact alarms are not allowed: reminders may be a few minutes late"
                else -> "notifications on, exact time allowed (${io.pixdroid.reminders.Reminders.all(context).size} pending)"
            },
            if (!notifs) "Settings > Apps > PixDroid > Notifications" else "Settings > Apps > PixDroid > Alarms & reminders"
        )

        // The alert itself: the pop-up needs "display over other apps", the lock-screen version needs full-screen notifications.
        val overlayOk = Settings.canDrawOverlays(context)
        val fullScreen = android.os.Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()
        val chan = context.getSystemService(android.app.NotificationManager::class.java)
            .getNotificationChannel(io.pixdroid.receiver.NotificationHelper.REMINDER_CHANNEL_ID)
        val chanOk = chan != null && chan.importance >= android.app.NotificationManager.IMPORTANCE_HIGH
        val sound = PixPrefs.from(context).reminderSound
        val soundOk = sound.isEmpty() || runCatching {
            context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(sound), "r")?.use { true } ?: false
        }.getOrDefault(false)
        out += Check(
            "reminder_alert", overlayOk && fullScreen && chanOk && soundOk,
            when {
                !overlayOk -> "'Display over other apps' is OFF: the pop-up cannot appear"
                !fullScreen -> "full-screen notifications are OFF: nothing shows on the lock screen"
                !chanOk -> "the 'Reminders (alarm)' notification channel is muted or missing"
                !soundOk -> "the chosen reminder song can no longer be opened (the default alarm sound will play)"
                else -> "pop-up allowed, lock-screen alert allowed, sound OK (${PixPrefs.from(context).reminderStyle})"
            },
            if (overlayOk && !fullScreen) "Preferences > Features > Reminder alert > Allow full-screen alerts"
            else "Settings > Apps > PixDroid > Display over other apps / Notifications > Reminders (alarm); then Preferences > Features > Reminder alert > Test the alert"
        )

        val mailOn = PixPrefs.from(context).mailEvents
        val mailListener = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        val calWrite = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
        out += Check(
            "mail_events", mailOn && mailListener && calWrite,
            when {
                !mailOn -> "Email to calendar is OFF: mails never reach the calendar"
                !mailListener -> "notification access is OFF: PixDroid cannot see your mail notifications"
                !calWrite -> "calendar write permission is missing"
                else -> "on; notification access and calendar permission OK (the mail app must show the message text in its notification)"
            },
            "Preferences > Features > Email to calendar (switch On, then Test); Settings > Notifications > Device & app notifications > PixDroid"
        )

        val lang = PixPrefs.from(context).wakeLanguage
        val model = VoskModelManager.isInstalled(context, lang)
        out += Check("wake_model", model, if (model) "offline model ($lang) installed: silent listening" else "offline model ($lang) NOT installed: the phone's recognizer is used (clicks, mic icon)")

        val crashes = AppLog.crashes()
        out += Check("crashes", crashes.isBlank(), if (crashes.isBlank()) "none recorded" else "a crash is recorded: see Debug > Log, top")

        val samsung = io.pixdroid.modes.PhoneSignals(context).samsungReport()
        // A SecurityException is Samsung refusing other apps, which nothing on the phone can change: not a failure.
        out += Check(
            "mode_detection", !samsung.startsWith("cannot") || "SecurityException" in samsung, "Samsung: $samsung",
            "Use a manual routine or the other conditions in Preferences > Assistant > Assistant modes"
        )

        val shortcuts = context.getSystemService(android.content.pm.ShortcutManager::class.java)
            ?.dynamicShortcuts.orEmpty().map { it.shortLabel.toString() }
        out += Check(
            "mode_shortcuts", shortcuts.isNotEmpty(), "shortcuts a routine can open: ${shortcuts.joinToString().ifEmpty { "none" }}",
            "Reopen PixDroid"
        )

        val alarmApp = context.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.showIntent?.creatorPackage
        out += Check("next_alarm", true, "next alarm set by: ${alarmApp ?: "none"}")

        val widgets = android.appwidget.AppWidgetManager.getInstance(context).installedProviders.count { it.provider.packageName == context.packageName }
        out += Check("widgets", widgets >= 5, "home screen widgets offered: $widgets of 5", "Reinstall PixDroid")

        val parked = java.io.File(context.dataDir, "spaces").list()?.size ?: 0
        out += Check("user_space", true, "${if (io.pixdroid.account.UserSpace.of(context).email() == null) "not signed in" else "signed in"}, $parked other space(s) on this phone")
        out += googleCheck(context)
        out += driveCheck(context)
        out += backendChecks(api)
        return out
    }

    private suspend fun driveCheck(context: Context): Check {
        if (!PixPrefs.from(context).saveToDrive) return Check("drive_sync", true, "saving on this phone only")
        val db: io.pixdroid.core.data.local.AppDatabase = org.koin.core.context.GlobalContext.get().get()
        return runCatching { io.pixdroid.account.DriveSync.sync(context, db) }.fold(
            { Check("drive_sync", true, "saved to Drive") },
            { Check("drive_sync", false, "not saved: ${it.message}", "Preferences > You and accounts > Sync now") }
        )
    }

    private suspend fun googleCheck(context: Context): Check {
        val email = io.pixdroid.account.UserSpace.of(context).email() ?: return Check("google_account", true, "not signed in")
        return withContext(Dispatchers.IO) {
            runCatching { GoogleAccount.token(context, "appdata") }.fold(
                { Check("google_account", true, "signed in, token received") },
                { Check("google_account", false, "no token: ${it.cause?.message ?: it.message}", "Preferences > You and accounts > Continue with Google") }
            )
        }
    }

    private suspend fun backendChecks(api: ConfigApiClient): List<Check> {
        val models: JsonObject = try {
            api.getModels()
        } catch (e: Exception) {
            return listOf(Check("backend", false, "cannot reach the backend: ${e.message}", "Restart the app"))
        }
        val out = mutableListOf(Check("backend", true, "reachable"))
        out += parseModels(models)
        return out
    }

    /** Pure so it can be unit tested: turns the /api/models answer into checks. */
    fun parseModels(models: JsonObject): List<Check> {
        val profiles: JsonArray = models["profiles"]?.jsonArray ?: JsonArray(emptyList())
        val saved = profiles.size
        val usable = models["usable"]?.jsonPrimitive?.intOrNull ?: saved
        val auto = models["auto_swap"]?.jsonPrimitive?.booleanOrNull == true
        val skipped = models["skipped"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
        val out = mutableListOf<Check>()
        out += Check("models_saved", saved > 0, "$saved saved")
        out += Check(
            "models_usable", usable == saved && saved > 0,
            if (usable == saved) "$usable of $saved usable" else "only $usable of $saved usable: ${skipped.joinToString("; ").ifEmpty { "restart the app" }}",
            "Edit the model: use provider/model, for example gemini/gemini-3-flash"
        )
        out += Check(
            "auto_swap", auto && usable >= 2,
            when {
                usable < 2 -> "needs two usable models to swap"
                auto -> "on"
                else -> "off"
            },
            "Models > Automatic swap"
        )
        return out
    }

    fun format(checks: List<Check>, log: String = ""): String = buildString {
        val bad = checks.count { !it.ok }
        appendLine("PixDroid self-test: ${checks.size - bad} ok, $bad need attention")
        for (c in checks) {
            appendLine("${if (c.ok) "[ok]  " else "[FAIL]"} ${c.name}: ${c.detail}")
            if (!c.ok && c.fix.isNotEmpty()) appendLine("        fix: ${c.fix}")
        }
        val failures = ReportCheck.problems(log)
        val changes = ReportCheck.changes(log).filter { "CHECK:" in it }
        appendLine()
        appendLine("Failures in the recorded log: ${if (failures.isEmpty()) "none" else ""}")
        (failures + changes).forEach { appendLine("- $it") }
        if (bad > 0 || failures.isNotEmpty() || changes.isNotEmpty()) appendLine("\n${ReportCheck.FIXER_ASK}")
    }
}
