package io.pixdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import io.pixdroid.assistant.NotificationStore
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NotificationsActionHandler : ActionHandler {
    override val supportedActions = setOf("read_notifications")

    override fun requiredPermissions(action: String): List<PermissionRequirement> = listOf(
        PermissionRequirement.Special(
            check = { ctx -> NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) },
            settingsIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            description = "Notification access"
        )
    )

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        val sinceMinutes = (request.intParam("since_minutes") ?: 720).coerceIn(1, 10080)
        val limit = (request.intParam("limit") ?: 50).coerceIn(1, 100)
        val appFilter = request.stringParam("app")?.trim()?.lowercase().orEmpty()

        val cutoff = System.currentTimeMillis() - sinceMinutes * 60_000L
        val fmt = SimpleDateFormat("EEE HH:mm", Locale.getDefault())

        // "brief" is set only by the daily brief; a question in chat still sees every app.
        val ignored = if (request.boolParam("brief") == true) io.pixdroid.prefs.PixPrefs.from(context).briefIgnoredApps else emptySet()
        val matches = NotificationStore.snapshot()
            .filter { it.timeMs >= cutoff && it.packageName !in ignored }
            .filter {
                appFilter.isEmpty() ||
                    it.appLabel.lowercase().contains(appFilter) ||
                    it.packageName.lowercase().contains(appFilter)
            }
            .sortedByDescending { it.timeMs }
            .take(limit)

        if (matches.isEmpty()) {
            return ToolResponse(
                request.requestId, true,
                result = "No notifications captured in the last $sinceMinutes minutes " +
                    "(only notifications received since notification access was enabled are available)."
            )
        }

        val out = formatNotifications(matches) { fmt.format(Date(it)) }
        return ToolResponse(request.requestId, true, result = out)
    }
}

/** Grouped by app (newest app first), repeats dropped, long texts cut: the same news in far fewer tokens. */
internal fun formatNotifications(items: List<io.pixdroid.assistant.CapturedNotification>, time: (Long) -> String): String {
    val unique = items.distinctBy { Triple(it.packageName, it.title, it.text) }
    return buildString {
        appendLine("${unique.size} notification(s), grouped by app, newest first:")
        unique.groupBy { it.appLabel }.forEach { (app, list) ->
            appendLine("$app:")
            list.forEach {
                append("- [").append(time(it.timeMs)).append("] ")
                append(listOf(it.title.take(100), it.text.take(200)).filter(String::isNotBlank).joinToString(" - ").replace('\n', ' '))
                appendLine()
            }
        }
    }
}
