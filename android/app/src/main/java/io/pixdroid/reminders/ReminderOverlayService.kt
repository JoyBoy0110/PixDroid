package io.pixdroid.reminders

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import io.pixdroid.AppLog
import java.text.DateFormat
import java.util.Date

/**
 * The reminder, as an alarm that pops over whatever you are doing: dimmed screen, big card, alarm sound,
 * vibration, Done / Snooze. Used when the phone is unlocked; on the lock screen the full-screen
 * notification (ReminderAlertActivity) does the same job, because Android never draws overlays there.
 */
class ReminderOverlayService : Service() {
    private data class Item(val id: Long, val text: String, val title: String)

    private val items = mutableListOf<Item>()
    private val handler = Handler(Looper.getMainLooper())
    private var view: View? = null
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private val giveUp = Runnable { timeOut() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val id = intent?.getLongExtra(ReminderScheduler.EXTRA_ID, -1L) ?: -1L
        val text = intent?.getStringExtra(ReminderScheduler.EXTRA_TEXT).orEmpty().ifEmpty { "Reminder" }
        val title = intent?.getStringExtra("title") ?: "Reminder"
        if (items.none { it.id == id }) items += Item(id, text, title)
        wakeScreen()
        if (player == null) startAlarm()
        render()
        handler.removeCallbacks(giveUp)
        handler.postDelayed(giveUp, GIVE_UP_MS)
        AppLog.add("reminder", "overlay shown for #$id (${items.size} active)")
        return START_NOT_STICKY
    }

    /** Done / Snooze / delete from anywhere else. */
    fun dismiss(id: Long) {
        handler.post {
            items.removeAll { it.id == id }
            if (items.isEmpty()) stopSelf() else render()
        }
    }

    private fun timeOut() {
        // Nobody answered: stop the noise but leave a quiet note so the reminder is not lost.
        val nm = getSystemService(NotificationManager::class.java)
        for (it in items) {
            val n = NotificationCompat.Builder(this, QUIET_CHANNEL)
                .setSmallIcon(io.pixdroid.backend.api.R.drawable.ic_notification)
                .setContentTitle("Missed reminder").setContentText(it.text)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT).setAutoCancel(true).build()
            runCatching { nm.notify(ReminderScheduler.notificationId(it.id), n) }
        }
        items.clear()
        stopSelf()
    }

    private fun render() {
        val wm = getSystemService(WindowManager::class.java)
        view?.let { runCatching { wm.removeView(it) } }
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val first = items.first()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F2101A2B")); cornerRadius = dp(28).toFloat()
                setStroke(dp(2), Color.parseColor("#4FD1E8"))
            }
        }
        card.addView(TextView(this).apply {
            text = first.title.uppercase(); textSize = 14f; letterSpacing = 0.2f
            setTextColor(Color.parseColor("#4FD1E8")); gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = first.text; textSize = 28f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(8))
        })
        card.addView(TextView(this).apply {
            text = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()) +
                if (items.size > 1) "  ·  +${items.size - 1} more" else ""
            textSize = 14f; setTextColor(Color.parseColor("#9AA7BC")); gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        })
        card.addView(Button(this).apply {
            text = "Done"; textSize = 18f
            setOnClickListener { act(ReminderScheduler.ACTION_DONE, first) }
        }, LinearLayout.LayoutParams(-1, dp(52)))
        card.addView(Button(this).apply {
            text = "Snooze ${ReminderScheduler.SNOOZE_MINUTES} min"; textSize = 16f
            setOnClickListener { act(ReminderScheduler.ACTION_SNOOZE, first) }
        }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })

        val root = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#B3000000"))
            setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(card, LinearLayout.LayoutParams(-1, -2))
        }
        val lp = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(root, lp)
            view = root
        } catch (e: Exception) {
            AppLog.error("reminder", e)
            view = null
        }
    }

    private fun act(action: String, item: Item) {
        sendBroadcast(
            Intent(this, ReminderReceiver::class.java).setAction(action)
                .putExtra(ReminderScheduler.EXTRA_ID, item.id).putExtra(ReminderScheduler.EXTRA_TEXT, item.text)
        )
        dismiss(item.id)
    }

    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        runCatching {
            if (wake?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java)
            wake = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "pixdroid:reminder"
            ).also { it.acquire(15_000L) }
        }
    }

    private fun startAlarm() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
                setDataSource(this@ReminderOverlayService, uri)
                isLooping = true
                prepare(); start()
            }
        }.onFailure { AppLog.error("reminder", it) }
        runCatching {
            @Suppress("DEPRECATION")
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 400, 600, 1500), 0))
        }
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(QUIET_CHANNEL, "Reminder alert", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "Shown while a reminder is ringing" }
        )
        val n: Notification = NotificationCompat.Builder(this, QUIET_CHANNEL)
            .setSmallIcon(io.pixdroid.backend.api.R.drawable.ic_notification)
            .setContentTitle("Reminder").setContentText("Ringing…").setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else startForeground(NOTIF_ID, n)
    }

    override fun onDestroy() {
        handler.removeCallbacks(giveUp)
        view?.let { runCatching { getSystemService(WindowManager::class.java).removeView(it) } }
        view = null
        runCatching { player?.stop(); player?.release() }
        player = null
        runCatching { @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel() }
        runCatching { if (wake?.isHeld == true) wake?.release() }
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val QUIET_CHANNEL = "pixdroid_reminder_active"
        private const val NOTIF_ID = 4107
        private const val GIVE_UP_MS = 2 * 60_000L

        @Volatile var instance: ReminderOverlayService? = null

        /** The overlay needs the "draw over other apps" permission and an unlocked phone. */
        fun canShow(context: Context): Boolean =
            Settings.canDrawOverlays(context) &&
                !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

        /** Starts the alarm overlay. Returns false when Android refuses (the caller falls back to the notification). */
        fun start(context: Context, id: Long, text: String, title: String = "Reminder"): Boolean = try {
            val i = Intent(context, ReminderOverlayService::class.java)
                .putExtra(ReminderScheduler.EXTRA_ID, id).putExtra(ReminderScheduler.EXTRA_TEXT, text)
                .putExtra("title", title)
            context.startForegroundService(i)
            true
        } catch (e: Exception) {
            AppLog.error("reminder", e)
            false
        }

        fun dismiss(id: Long) { instance?.dismiss(id) }
    }
}
