package io.pixdroid.wake

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.service.voice.VoiceInteractionService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.pixdroid.assistant.AssistantActivity
import io.pixdroid.assistant.AssistantService
import io.pixdroid.assistant.PixInteractionService
import io.pixdroid.prefs.PixPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Always-on listener for the user's wake-up names. When a name is heard it hands the microphone
 * to the voice assistant and resumes listening after the conversation ends.
 */
class WakeWordService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engine: WakeEngine? = null
    @Volatile private var downloading = false
    @Volatile private var offlineReady = false
    private var lastDownloadTry = 0L

    /**
     * The phone's speech recognizer keeps the microphone open and streams to Google, which is what
     * made the mic seem to trigger by itself. The offline engine is silent, so fetch its model once.
     */
    private fun ensureOfflineModel(prefs: PixPrefs, names: List<String>) {
        val hebrew = names.any { n -> n.any { it in '\u0590'..'\u05FF' } }
        val lang = prefs.wakeLanguage
        if (hebrew || downloading) return
        if (VoskModelManager.isInstalled(this, lang)) return
        if (System.currentTimeMillis() - lastDownloadTry < 30 * 60_000L) return
        lastDownloadTry = System.currentTimeMillis()
        downloading = true
        io.pixdroid.AppLog.add("wake", "downloading the offline wake-word model ($lang) so listening is silent and private")
        scope.launch(Dispatchers.IO) {
            val ok = try { VoskModelManager.download(this@WakeWordService, lang) } catch (_: Throwable) { false }
            downloading = false
            io.pixdroid.AppLog.add("wake", if (ok) "offline wake-word model ready, switching to it" else "offline model download failed; will retry later")
            if (ok) offlineReady = true
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            PixPrefs.from(this).wakeEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            if (withoutNotification(this)) {
                // The system holds the assistant connection, which is what allows the microphone here.
                io.pixdroid.AppLog.add("wake", "listening without a notification (test)")
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            // A restart from the background may not use the microphone; opening the app starts it again.
            io.pixdroid.AppLog.add("wake", "cannot listen from the background: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        io.pixdroid.AppLog.add("wake", "service started, names=${PixPrefs.from(this).wakeNames}")
        scope.launch { safeLoop() }
        return START_STICKY
    }

    /** Keeps listening after any failure instead of letting an exception take the app down. */
    private suspend fun safeLoop() {
        var failures = 0
        var lastFailure = 0L
        while (scope.isActive) {
            try {
                loop()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastFailure > HEALTHY_MS) failures = 0
                lastFailure = now
                failures++
                io.pixdroid.AppLog.add("wake", "listener failed (#$failures): ${t.javaClass.simpleName}: ${t.message}")
                runCatching { engine?.stop() }; engine = null
                if (failures >= 5) {
                    io.pixdroid.AppLog.add("wake", "giving up after 5 failures; turn wake-up off and on to retry")
                    PixPrefs.from(this).wakeEnabled = false
                    stopSelf()
                    return
                }
                delay(2000L * failures)
            }
        }
    }

    private suspend fun loop() {
        while (scope.isActive) {
            val prefs = PixPrefs.from(this)
            val names = wakePhrases(prefs.wakePrefix, prefs.wakeNames)
            if (names.isEmpty() || WakeControl.paused || AssistantService.running || !screenAllows(prefs)) {
                engine?.stop(); engine = null
                delay(1000)
                continue
            }
            ensureOfflineModel(prefs, names)
            offlineReady = false
            val e = pickEngine(prefs, names)
            io.pixdroid.AppLog.add("wake", "listening with ${e.javaClass.simpleName} for $names")
            engine = e
            var heard: String? = null
            try {
                e.start(names) { heard = it }
                while (scope.isActive && heard == null && !e.failed && !WakeControl.paused && !AssistantService.running && !offlineReady && screenAllows(prefs)) {
                    delay(250)
                    // Changed wake names take effect without switching wake-up off and on.
                    if (wakePhrases(prefs.wakePrefix, prefs.wakeNames) != names) break
                }
            } finally {
                e.stop()
                if (engine === e) engine = null
            }
            check(!e.failed) { "the wake engine stopped" }
            if (wakePhrases(prefs.wakePrefix, prefs.wakeNames) != names) continue
            if (heard == null && offlineReady) continue
            if (heard == null) {
                io.pixdroid.AppLog.add("wake", "listener paused: " + when {
                    WakeControl.paused -> "recording a voice sample"
                    !screenAllows(prefs) -> "screen is off (wake word set to screen-on only)"
                    else -> "assistant is running"
                })
            }
            val name = heard ?: continue
            io.pixdroid.AppLog.add("wake", "heard \"$name\", starting the assistant")
            launchAssistant(name)
            // Wait for the assistant to appear, then to finish, before listening again.
            var waited = 0
            while (!AssistantService.running && waited < 40) { delay(250); waited++ }
            if (!AssistantService.running) io.pixdroid.AppLog.add("wake", "assistant did not start within 10s")
            while (AssistantService.running) delay(1000)
            delay(800)
        }
    }

    /** With "screen on only", nothing listens while the screen is off. */
    private fun screenAllows(prefs: PixPrefs): Boolean =
        prefs.wakeWhen != "screen" || getSystemService(android.os.PowerManager::class.java).isInteractive

    private fun pickEngine(prefs: PixPrefs, names: List<String>): WakeEngine {
        val lang = prefs.wakeLanguage
        // Vosk models only cover their own language's alphabet; Hebrew names always use the phone recognizer.
        val hebrew = names.any { n -> n.any { it in '\u0590'..'\u05FF' } }
        val offlineOk = !hebrew && VoskModelManager.isInstalled(this, lang)
        io.pixdroid.AppLog.add("wake", "engine choice: setting=${prefs.wakeEngine} language=$lang hebrewName=$hebrew offlineModelInstalled=$offlineOk")
        return if (offlineOk) VoskWakeEngine(VoskModelManager.modelDir(this, lang)) else SpeechWakeEngine(this)
    }

    private fun launchAssistant(heardName: String) {
        val canOverlay = android.provider.Settings.canDrawOverlays(this)
        if (!canOverlay) {
            io.pixdroid.AppLog.add("wake", "overlay permission missing: asking through a notification")
        }
        try {
            if (!canOverlay) throw IllegalStateException("overlay permission missing")
            startForegroundService(Intent(this, AssistantService::class.java))
            return
        } catch (e: Exception) {
            io.pixdroid.AppLog.add("wake", "could not start the assistant directly (${e.message}); using a notification")
            // Background start refused: fall back to a full-screen notification.
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Its own category: switching the listening notification off must not switch this off too.
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(HEARD_CHANNEL, "Wake-up name heard", NotificationManager.IMPORTANCE_HIGH)
        )
        val n = NotificationCompat.Builder(this, HEARD_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Heard \"$heardName\"")
            .setContentText(if (canOverlay) "Tap to talk to PixDroid" else "Tap to allow 'Display over other apps', then say the name again")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(open, true)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        createListeningChannel(this)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val names = PixPrefs.from(this).wakeNames.joinToString(", ")
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("PixDroid is listening")
            .setContentText("Say: $names")
            .setOngoing(true)
            .addAction(0, "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        running = false
        engine?.stop()
        VoskWakeEngine.releaseModel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** "hey" + ["Pix"] -> ["hey Pix"]; a blank prefix leaves the names alone. */
        fun wakePhrases(prefix: String, names: List<String>): List<String> {
            val p = prefix.trim()
            return if (p.isEmpty()) names else names.map { "$p ${it.trim()}" }
        }

        @Volatile var running = false
            private set
        private const val HEALTHY_MS = 10 * 60_000L
        internal const val CHANNEL = "pix_wake"
        internal const val HEARD_CHANNEL = "pix_wake_heard"
        private const val NOTIF_ID = 3001
        private const val ACTION_STOP = "io.pixdroid.wake.STOP"

        fun createListeningChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Wake-up listening", NotificationManager.IMPORTANCE_LOW)
            )
        }

        /** The test mode: switched on, and PixDroid is the phone's digital assistant. Otherwise the usual way. */
        fun withoutNotification(context: Context): Boolean = PixPrefs.from(context).wakeNoNotification &&
            VoiceInteractionService.isActiveService(context, ComponentName(context, PixInteractionService::class.java))

        fun start(context: Context) {
            val intent = Intent(context, WakeWordService::class.java)
            runCatching {
                if (withoutNotification(context)) context.startService(intent)
                else ContextCompat.startForegroundService(context, intent)
            }
                .onFailure { io.pixdroid.AppLog.add("wake", "could not start: ${it.message}") }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
