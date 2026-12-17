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
import io.pixdroid.prefs.PixPrefs
import android.content.res.Configuration
import android.net.Uri
import android.widget.FrameLayout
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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (items.isNotEmpty()) render() // rotation / fold / split screen: lay out again for the new size
    }

    private fun render() {
        val wm = getSystemService(WindowManager::class.java)
        view?.let { runCatching { wm.removeView(it) } }
        val prefs = PixPrefs.from(this)
        val accent = prefs.reminderColor
        val siri = prefs.reminderStyle == "siri"
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        // Everything scales with the screen: a phone portrait, a landscape phone, a fold or a tablet.
        val cfg = resources.configuration
        val wDp = cfg.screenWidthDp.coerceAtLeast(240)
        val hDp = cfg.screenHeightDp.coerceAtLeast(240)
        val landscape = wDp > hDp
        val cardWidthDp = if (landscape) minOf(wDp - 48, 560) else minOf(wDp - 40, 520)
        val scale = (minOf(wDp, hDp) / 360f).coerceIn(0.8f, 1.6f)
        val textSp = (if (landscape) 24f else 28f) * scale
        val fg = if (Color.luminance(accent) > 0.6f) Color.BLACK else Color.WHITE

        val first = items.first()
        val sk = io.pixdroid.widget.skinOf(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(20))
            background = GradientDrawable().apply {
                cornerRadius = dp(28).toFloat()
                // The card follows the app's design style (classic, refined, liquid glass, minimal) and light/dark.
                when (sk.style) {
                    io.pixdroid.core.ui.theme.DesignStyle.CLASSIC -> { setColor(if (sk.dark) Color.parseColor("#F2101A2B") else Color.parseColor("#F5FFFFFF")); setStroke(dp(2), accent) }
                    io.pixdroid.core.ui.theme.DesignStyle.REFINED -> setColor(if (sk.dark) Color.parseColor("#FA1D1E25") else Color.WHITE)
                    io.pixdroid.core.ui.theme.DesignStyle.GLASS -> {
                        colors = if (sk.dark) intArrayOf(Color.parseColor("#F02B2860"), Color.parseColor("#F0161A3B")) else intArrayOf(Color.parseColor("#F5FFFFFF"), Color.parseColor("#F0DCE6FF"))
                        orientation = GradientDrawable.Orientation.TOP_BOTTOM
                        setStroke(dp(1), if (sk.dark) Color.parseColor("#80FFFFFF") else Color.WHITE)
                    }
                    io.pixdroid.core.ui.theme.DesignStyle.MINIMAL -> { setColor(if (sk.dark) Color.BLACK else Color.WHITE); setStroke(dp(1), if (sk.dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#22000000")) }
                }
            }
        }
        card.addView(TextView(this).apply {
            text = first.title.uppercase(); textSize = 13f * scale; letterSpacing = 0.2f
            setTextColor(accent); gravity = Gravity.CENTER
        })
        card.addView(TextView(this).apply {
            text = first.text; textSize = textSp; typeface = Typeface.DEFAULT_BOLD
            setTextColor(sk.text); gravity = Gravity.CENTER
            maxLines = if (landscape) 3 else 6; ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(14), 0, dp(8))
        })
        card.addView(TextView(this).apply {
            text = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()) +
                if (items.size > 1) "  ·  +${items.size - 1} more" else ""
            textSize = 14f * scale; setTextColor(sk.textSoft); gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(16))
        })
        fun accentButton(label: String, filled: Boolean, onClick: () -> Unit) = Button(this).apply {
            text = label; textSize = (if (filled) 18f else 16f) * scale; isAllCaps = false
            setTextColor(if (filled) fg else sk.text)
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                if (filled) setColor(accent) else { setColor(Color.TRANSPARENT); setStroke(dp(2), accent) }
            }
            setOnClickListener { onClick() }
        }
        val done = accentButton("Done", true) { act(ReminderScheduler.ACTION_DONE, first) }
        val snooze = accentButton("Snooze ${ReminderScheduler.SNOOZE_MINUTES} min", false) { act(ReminderScheduler.ACTION_SNOOZE, first) }
        val btnH = dp((52 * scale).toInt())
        if (landscape) { // side by side, so the card stays short
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(snooze, LinearLayout.LayoutParams(0, btnH, 1f).apply { marginEnd = dp(8) })
                addView(done, LinearLayout.LayoutParams(0, btnH, 1f).apply { marginStart = dp(8) })
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            card.addView(done, LinearLayout.LayoutParams(-1, btnH))
            card.addView(snooze, LinearLayout.LayoutParams(-1, btnH).apply { topMargin = dp(10) })
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#B3000000"))
            addView(ReminderGlowView(this@ReminderOverlayService, animated = siri, accent = accent),
                FrameLayout.LayoutParams(-1, -1))
            addView(card, FrameLayout.LayoutParams(dp(cardWidthDp), -2, Gravity.CENTER))
            // Keep the card clear of the status bar, navigation bar and camera cut-out.
            setOnApplyWindowInsetsListener { v, ins ->
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                ins
            }
        }
        val lp = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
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
        val chosen = PixPrefs.from(this).reminderSound
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        // The song you picked first; if it is gone or unreadable, the phone's alarm sound.
        for (uri in listOfNotNull(chosen.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }, fallback)) {
            val ok = runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                    )
                    setDataSource(this@ReminderOverlayService, uri)
                    isLooping = true
                    prepare(); start()
                }
            }.onFailure {
                AppLog.add("reminder", "sound $uri failed: ${it.message}")
                runCatching { player?.release() }; player = null
            }.isSuccess
            if (ok) break
        }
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
