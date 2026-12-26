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
    const val EXTRA_TEXT = "text"
    const val SNOOZE_MINUTES = 10

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    // The text travels with the buttons: a one-off reminder is already deleted when you press Done or Snooze.
    private fun pending(context: Context, id: Long, action: String = ACTION_FIRE, text: String? = null) =
        PendingIntent.getBroadcast(
            context, id.toInt() * 4 + when (action) { ACTION_DONE -> 1; ACTION_SNOOZE -> 2; else -> 0 },
            Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id).putExtra(EXTRA_TEXT, text),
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
        ReminderOverlayService.dismiss(id)
        context.sendBroadcast(Intent(ReminderAlertActivity.ACTION_CLOSE).setPackage(context.packageName))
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

    /** [ringing]: the service is already playing the alarm, so this only puts the card on screen. */
    fun show(context: Context, r: Reminder, missed: Boolean = false, ringing: Boolean = false) {
        NotificationHelper.createNotificationChannel(context)
        val title = if (missed) "Missed reminder" else "Reminder"
        val alert = PendingIntent.getActivity(
            context, r.id.toInt() * 4 + 3,
            Intent(context, ReminderAlertActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_ID, r.id).putExtra(EXTRA_TEXT, r.text).putExtra("title", title),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val channel = if (ringing) NotificationHelper.REMINDER_CARD_CHANNEL_ID else NotificationHelper.REMINDER_CHANNEL_ID
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(io.pixdroid.backend.api.R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(r.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(alert)
            .setFullScreenIntent(alert, true)
            .setOngoing(true) // stays (and keeps ringing) until Done or Snooze, like an alarm
            .setTimeoutAfter(3 * 60_000L)
            .addAction(0, "Done", pending(context, r.id, ACTION_DONE, r.text))
            .addAction(0, "Snooze $SNOOZE_MINUTES min", pending(context, r.id, ACTION_SNOOZE, r.text))
            .build()
        if (!ringing) n.flags = n.flags or android.app.Notification.FLAG_INSISTENT // repeat the alarm sound until dismissed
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
        val now = System.currentTimeMillis()
        val text = intent.getStringExtra(ReminderScheduler.EXTRA_TEXT)
        val r = Reminders.get(context, id)
        if (r == null && intent.action == ReminderScheduler.ACTION_FIRE) return
        when (intent.action) {
            ReminderScheduler.ACTION_FIRE -> {
                r ?: return
                val overlay = ReminderOverlayService.canShow(context)
                // The service rings in every case. Unlocked: its card pops over the screen. Locked: a full-screen card.
                val ringing = ReminderOverlayService.start(context, r.id, r.text)
                AppLog.add("reminder", "fired #$id overlay=$overlay ringing=$ringing exact=${ReminderScheduler.canScheduleExact(context)}")
                if (!(overlay && ringing)) ReminderScheduler.show(context, r, ringing = ringing)
                val next = Reminders.nextTrigger(r.at, r.repeat, now)
                if (next != null) {
                    val n = r.copy(at = next)
                    Reminders.update(context, n)
                    ReminderScheduler.schedule(context, n)
                } else Reminders.remove(context, id)
            }
            ReminderScheduler.ACTION_DONE -> {
                ReminderOverlayService.dismiss(id)
                context.getSystemService(NotificationManager::class.java).cancel(ReminderScheduler.notificationId(id))
                context.sendBroadcast(Intent(ReminderAlertActivity.ACTION_CLOSE).setPackage(context.packageName))
            }
            ReminderScheduler.ACTION_SNOOZE -> {
                ReminderOverlayService.dismiss(id)
                context.getSystemService(NotificationManager::class.java).cancel(ReminderScheduler.notificationId(id))
                context.sendBroadcast(Intent(ReminderAlertActivity.ACTION_CLOSE).setPackage(context.packageName))
                if (id < 0) return // the "Test the alert" preview
                // A snooze is a one-off copy; a repeating reminder keeps its own schedule.
                val once = Reminders.add(context, text ?: r?.text ?: "Reminder", now + ReminderScheduler.SNOOZE_MINUTES * 60_000L, "none")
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
