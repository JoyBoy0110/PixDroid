package io.pixdroid.reminders

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import io.pixdroid.AppLog
import io.pixdroid.MainActivity
import io.pixdroid.receiver.NotificationHelper

object ReminderScheduler {
    const val ACTION_FIRE = "io.pixdroid.reminder.FIRE"
    const val ACTION_DONE = "io.pixdroid.reminder.DONE"
    const val ACTION_SNOOZE = "io.pixdroid.reminder.SNOOZE"
    const val EXTRA_ID = "id"
    const val SNOOZE_MINUTES = 10

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun pending(context: Context, id: Long, action: String = ACTION_FIRE) = PendingIntent.getBroadcast(
        context, id.toInt(),
        Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Arms the alarm. Returns false when Android only allows an approximate time (the user can allow exact ones). */
    fun schedule(context: Context, r: Reminder): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        val exact = canScheduleExact(context)
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pending(context, r.id))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pending(context, r.id))
        } catch (e: SecurityException) {
            AppLog.error("reminder", e)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pending(context, r.id))
            return false
        }
        AppLog.add("reminder", "scheduled #${r.id} at ${r.at} exact=$exact repeat=${r.repeat}")
        return exact
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(AlarmManager::class.java).cancel(pending(context, id))
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(id))
    }

    /** After a reboot, an app update or a time zone change: re-arm everything, and show what was missed. */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        for (r in Reminders.all(context)) {
            if (r.at > now) { schedule(context, r); continue }
            // Missed while the phone was off: say so now, then carry on if it repeats.
            show(context, r, missed = true)
            val next = Reminders.nextTrigger(r.at, r.repeat, now)
            if (next != null) { val n = r.copy(at = next); Reminders.update(context, n); schedule(context, n) } else Reminders.remove(context, r.id)
        }
    }

    fun notificationId(id: Long) = 3000 + id.toInt()

    fun show(context: Context, r: Reminder, missed: Boolean = false) {
        NotificationHelper.createNotificationChannel(context)
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, NotificationHelper.REMINDER_CHANNEL_ID)
            .setSmallIcon(io.pixdroid.backend.api.R.drawable.ic_notification)
            .setContentTitle(if (missed) "Missed reminder" else "Reminder")
            .setContentText(r.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(0, "Done", pending(context, r.id, ACTION_DONE))
            .addAction(0, "Snooze $SNOOZE_MINUTES min", pending(context, r.id, ACTION_SNOOZE))
            .build()
        try {
            context.getSystemService(NotificationManager::class.java).notify(notificationId(r.id), n)
        } catch (e: SecurityException) {
            AppLog.error("reminder", e)
        }
    }
}

/** Receives the alarm and the Done / Snooze buttons of the notification. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(ReminderScheduler.EXTRA_ID, -1L)
        val r = Reminders.get(context, id) ?: return
        val now = System.currentTimeMillis()
        when (intent.action) {
            ReminderScheduler.ACTION_FIRE -> {
                AppLog.add("reminder", "fired #$id")
                ReminderScheduler.show(context, r)
                val next = Reminders.nextTrigger(r.at, r.repeat, now)
                if (next != null) {
                    val n = r.copy(at = next)
                    Reminders.update(context, n)
                    ReminderScheduler.schedule(context, n)
                } else Reminders.remove(context, id)
            }
            ReminderScheduler.ACTION_DONE ->
                context.getSystemService(NotificationManager::class.java).cancel(ReminderScheduler.notificationId(id))
            ReminderScheduler.ACTION_SNOOZE -> {
                context.getSystemService(NotificationManager::class.java).cancel(ReminderScheduler.notificationId(id))
                // A snooze is a one-off copy; a repeating reminder keeps its own schedule.
                val once = Reminders.add(context, r.text, now + ReminderScheduler.SNOOZE_MINUTES * 60_000L, "none")
                ReminderScheduler.schedule(context, once)
            }
        }
    }
}

/** Re-arms reminders after a reboot, an app update or a clock / time zone change. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppLog.add("reminder", "re-arming reminders after ${intent.action}")
        ReminderScheduler.rescheduleAll(context)
    }
}
