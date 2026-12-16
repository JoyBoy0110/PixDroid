package io.pixdroid.wake

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.pixdroid.assistant.AssistantActivity
import io.pixdroid.assistant.AssistantService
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
        startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        while (scope.isActive) {
            val prefs = PixPrefs.from(this)
            val names = prefs.wakeNames
            if (names.isEmpty() || WakeControl.paused || AssistantService.running) {
                engine?.stop(); engine = null
                delay(1000)
                continue
            }
            val e = pickEngine(prefs, names)
            engine = e
            var heard: String? = null
            e.start(names) { heard = it }
            while (scope.isActive && heard == null && !WakeControl.paused && !AssistantService.running) {
                delay(250)
            }
            e.stop()
            engine = null
            val name = heard ?: continue
            launchAssistant(name)
            // Wait for the assistant to appear, then to finish, before listening again.
            var waited = 0
            while (!AssistantService.running && waited < 40) { delay(250); waited++ }
            while (AssistantService.running) delay(1000)
            delay(800)
        }
    }

    private fun pickEngine(prefs: PixPrefs, names: List<String>): WakeEngine {
        val lang = prefs.wakeLanguage
        // Vosk models only cover their own language's alphabet; Hebrew names always use the phone recognizer.
        val hebrew = names.any { n -> n.any { it in '\u0590'..'\u05FF' } }
        val offlineOk = !hebrew && VoskModelManager.isInstalled(this, lang)
        return when (prefs.wakeEngine) {
            "google" -> SpeechWakeEngine(this)
            else -> if (offlineOk) VoskWakeEngine(VoskModelManager.modelDir(this, lang)) else SpeechWakeEngine(this)
        }
    }

    private fun launchAssistant(heardName: String) {
        try {
            startForegroundService(Intent(this, AssistantService::class.java))
            return
        } catch (_: Exception) {
            // Background start refused: fall back to a full-screen notification.
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Heard \"$heardName\"")
            .setContentText("Tap to talk to PixDroid")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(open, true)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Wake-up listening", NotificationManager.IMPORTANCE_LOW)
        )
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
        engine?.stop()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "pix_wake"
        private const val NOTIF_ID = 3001
        private const val ACTION_STOP = "io.pixdroid.wake.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
