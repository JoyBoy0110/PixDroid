package io.pixdroid.assistant

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** One captured notification (kept in memory only, never written to disk). */
data class CapturedNotification(
    val key: String,
    val timeMs: Long,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
)

/** Small in-memory ring buffer shared by the listener service and the tool handler. */
object NotificationStore {
    private const val MAX = 300
    private val items = ArrayList<CapturedNotification>()

    @Synchronized
    fun put(n: CapturedNotification) {
        items.removeAll { it.key == n.key }
        items.add(n)
        while (items.size > MAX) items.removeAt(0)
    }

    @Synchronized
    fun snapshot(): List<CapturedNotification> = items.toList()
}

class PixDroidNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            activeNotifications?.forEach { capture(it) }
        } catch (_: Exception) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        capture(sbn)
    }

    private fun capture(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val main = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        // Inbox-style mail notifications keep the message in the lines; the sub text is often the account.
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n") { it.toString() }.orEmpty()
        val text = if (lines.isBlank() || main.contains(lines)) main else listOf(main, lines).filter { it.isNotBlank() }.joinToString("\n")
        if (title.isBlank() && text.isBlank()) return

        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            sbn.packageName
        }

        val captured = CapturedNotification(
            key = sbn.key,
            timeMs = sbn.postTime,
            packageName = sbn.packageName,
            appLabel = label,
            title = title,
            text = text,
        )
        NotificationStore.put(captured)
        MailEvents.onNotification(this, captured)
    }
}
