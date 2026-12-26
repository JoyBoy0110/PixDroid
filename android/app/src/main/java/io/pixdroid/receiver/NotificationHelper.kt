package io.pixdroid.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import io.pixdroid.backend.api.R

object NotificationHelper {

    private const val CHANNEL_ID = "pixdroid_messages"
    private const val NOTIFICATION_ID = 1001

    const val ASSISTANT_CHANNEL_ID = "pixdroid_assistant"

    const val GATEWAY_CHANNEL_ID = "pixdroid_gateway"

    /** Reminders ring like a clock alarm: alarm sound, vibration, full-screen on the lock screen. */
    const val REMINDER_CHANNEL_ID = "pixdroid_reminder_alarm"
    const val REMINDER_CARD_CHANNEL_ID = "pixdroid_reminder_card"
    private const val OLD_REMINDER_CHANNEL_ID = "pixdroid_reminders"

    fun createNotificationChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)

        val messageChannel = NotificationChannel(
            CHANNEL_ID,
            context.getString(io.pixdroid.R.string.notification_channel_messages),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(io.pixdroid.R.string.notification_channel_messages_desc)
        }
        manager.createNotificationChannel(messageChannel)

        val assistantChannel = NotificationChannel(
            ASSISTANT_CHANNEL_ID,
            context.getString(io.pixdroid.R.string.notification_channel_assistant),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(io.pixdroid.R.string.notification_channel_assistant_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(assistantChannel)

        manager.deleteNotificationChannel(OLD_REMINDER_CHANNEL_ID) // was a silent text notification
        val alarmSound = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
        val reminderChannel = NotificationChannel(
            REMINDER_CHANNEL_ID, "Reminders (alarm)", NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Reminders you ask PixDroid to set. They ring like an alarm."
            setSound(
                alarmSound,
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 400, 600, 400, 600)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true) // only takes effect if the user allows it in Android settings
        }
        manager.createNotificationChannel(reminderChannel)

        // The same card without sound, for when the reminder service is already ringing.
        manager.createNotificationChannel(
            NotificationChannel(REMINDER_CARD_CHANNEL_ID, "Reminders (screen)", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }
        )

        val gatewayChannel = NotificationChannel(
            GATEWAY_CHANNEL_ID,
            context.getString(io.pixdroid.R.string.notification_channel_gateway),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(io.pixdroid.R.string.notification_channel_gateway_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(gatewayChannel)
    }

    fun showMessageNotification(context: Context, raw: String) {
        val content = io.pixdroid.feature.chat.component.stripCalendarCard(raw)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pendingIntent = PendingIntent.getActivity(
            context, 0, launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(io.pixdroid.R.string.notification_title))
            .setContentText(content.take(200))
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.take(1000)))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification)
    }
}
