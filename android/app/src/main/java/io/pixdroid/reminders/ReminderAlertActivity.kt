package io.pixdroid.reminders

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextClock
import io.pixdroid.prefs.PixPrefs
import java.text.DateFormat
import java.util.Date

/**
 * The full-screen face of a reminder, shown over the lock screen like a clock alarm.
 * The sound and vibration come from the notification; this screen has Done and Snooze.
 */
class ReminderAlertActivity : Activity() {
    private val closer = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        val text = intent.getStringExtra(ReminderScheduler.EXTRA_TEXT).orEmpty().ifEmpty { "Reminder" }
        val title = intent.getStringExtra("title") ?: "Reminder"

        fun send(action: String) {
            sendBroadcast(
                Intent(this, ReminderReceiver::class.java).setAction(action)
                    .putExtra(ReminderScheduler.EXTRA_ID, id).putExtra(ReminderScheduler.EXTRA_TEXT, text)
            )
            finish()
        }
        val prefs = PixPrefs.from(this)
        val sk = io.pixdroid.widget.skinOf(this)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val landscape = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val card = reminderCard(
            this, title, text, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()), 0,
            prefs.reminderColor, landscape, 1f,
            onDone = { send(ReminderScheduler.ACTION_DONE) },
            onSnooze = { send(ReminderScheduler.ACTION_SNOOZE) },
        )
        // Same card, colour and glow as the pop-up, with a clock above it.
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor(if (sk.dark) "#050817" else "#EDF0FA"))
            addView(ReminderGlowView(this@ReminderAlertActivity, animated = prefs.reminderStyle == "siri", accent = prefs.reminderColor),
                FrameLayout.LayoutParams(-1, -1))
            if (!landscape) addView(TextClock(this@ReminderAlertActivity).apply {
                textSize = 92f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                setTextColor(sk.text); gravity = Gravity.CENTER; fontFeatureSettings = "tnum"
            }, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(72) })
            addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(20), 0, dp(20), dp(34)) })
        }
        setContentView(root)

        val filter = IntentFilter(ACTION_CLOSE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(closer, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(closer, filter)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(closer) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_CLOSE = "io.pixdroid.reminder.CLOSE_ALERT"
    }
}
