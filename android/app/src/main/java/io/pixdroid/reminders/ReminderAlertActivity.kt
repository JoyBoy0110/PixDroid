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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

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
        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.parseColor("#0B1220"))
        }
        root.addView(TextView(this).apply {
            this.text = title.uppercase(); textSize = 16f; setTextColor(Color.parseColor("#4FD1E8"))
            gravity = Gravity.CENTER; letterSpacing = 0.2f
        })
        root.addView(TextView(this).apply {
            this.text = text; textSize = 32f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setPadding(0, pad, 0, pad * 2)
        })
        root.addView(Button(this).apply {
            this.text = "Done"; textSize = 20f
            setOnClickListener { send(ReminderScheduler.ACTION_DONE) }
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(Button(this).apply {
            this.text = "Snooze ${ReminderScheduler.SNOOZE_MINUTES} min"; textSize = 18f
            setOnClickListener { send(ReminderScheduler.ACTION_SNOOZE) }
        }, LinearLayout.LayoutParams(-1, -2))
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
