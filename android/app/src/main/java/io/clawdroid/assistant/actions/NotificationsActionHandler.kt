package io.clawdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import io.clawdroid.assistant.NotificationStore
import io.clawdroid.core.data.remote.dto.ToolRequest
import io.clawdroid.core.data.remote.dto.ToolResponse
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

        val matches = NotificationStore.snapshot()
            .filter { it.timeMs >= cutoff }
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

        val out = buildString {
            appendLine("${matches.size} notification(s), newest first:")
            matches.forEach {
                append("[").append(fmt.format(Date(it.timeMs))).append("] ")
                append(it.appLabel).append(": ")
                if (it.title.isNotBlank()) append(it.title.take(120))
                if (it.text.isNotBlank()) {
                    if (it.title.isNotBlank()) append(" - ")
                    append(it.text.take(300).replace('\n', ' '))
                }
                appendLine()
            }
        }
        return ToolResponse(request.requestId, true, result = out)
    }
}
