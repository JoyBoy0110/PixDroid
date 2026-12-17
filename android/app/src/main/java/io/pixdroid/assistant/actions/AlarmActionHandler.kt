package io.pixdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import io.pixdroid.AppForeground
import io.pixdroid.MainActivity
import io.pixdroid.reminders.ReminderScheduler
import io.pixdroid.reminders.Reminders
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse

class AlarmActionHandler : ActionHandler {
    override val supportedActions = setOf("set_alarm", "set_timer", "dismiss_alarm", "show_alarms", "set_reminder", "list_reminders", "delete_reminder")

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        return when (request.action) {
            "set_alarm" -> handleSetAlarm(request, context)
            "set_timer" -> handleSetTimer(request, context)
            "dismiss_alarm" -> handleDismissAlarm(request, context)
            "show_alarms" -> handleShowAlarms(request, context)
            "set_reminder" -> handleSetReminder(request, context)
            "list_reminders" -> handleListReminders(request, context)
            "delete_reminder" -> handleDeleteReminder(request, context)
            else -> ToolResponse(request.requestId, false, error = "Unknown alarm action: ${request.action}")
        }
    }

    private fun handleSetReminder(request: ToolRequest, context: Context): ToolResponse {
        val text = request.stringParam("text")?.trim().orEmpty()
        if (text.isEmpty()) return ToolResponse(request.requestId, false, error = "text required")
        val now = System.currentTimeMillis()
        val at = request.intParam("in_minutes")?.let { now + it * 60_000L }
            ?: request.stringParam("time")?.let { Reminders.parseLocal(it) }
            ?: return ToolResponse(request.requestId, false, error = "time (like 2026-12-17T17:00:00) or in_minutes required")
        if (at <= now) {
            return ToolResponse(request.requestId, false, error = "That time has already passed. Ask for a time in the future.")
        }
        val repeat = request.stringParam("repeat")?.takeIf { it in setOf("daily", "weekly", "weekdays") } ?: "none"
        val r = Reminders.add(context, text, at, repeat)
        val exact = ReminderScheduler.schedule(context, r)
        val approx = if (exact) "" else " (approximate time: allow Alarms & reminders for PixDroid for exact)"
        return ToolResponse(request.requestId, true, result = "Reminder set: ${Reminders.describe(r)}$approx")
    }

    private fun handleListReminders(request: ToolRequest, context: Context): ToolResponse {
        val items = Reminders.all(context)
        if (items.isEmpty()) return ToolResponse(request.requestId, true, result = "No reminders.")
        val lines = items.joinToString("\n") { "${it.id}: ${Reminders.describe(it)}" }
        return ToolResponse(request.requestId, true, result = "Reminders (${items.size}):\n$lines")
    }

    private fun handleDeleteReminder(request: ToolRequest, context: Context): ToolResponse {
        val key = request.stringParam("id") ?: request.stringParam("match")
            ?: return ToolResponse(request.requestId, false, error = "id or match required")
        val found = Reminders.find(context, key)
        if (found.isEmpty()) return ToolResponse(request.requestId, true, result = "No reminder matches \"$key\".")
        if (found.size > 1 && key.toLongOrNull() == null) {
            val lines = found.joinToString("\n") { "${it.id}: ${Reminders.describe(it)}" }
            return ToolResponse(request.requestId, true, result = "Several reminders match, ask which one (or use its id):\n$lines")
        }
        found.forEach { ReminderScheduler.cancel(context, it.id); Reminders.remove(context, it.id) }
        return ToolResponse(request.requestId, true, result = "Deleted reminder: ${Reminders.describe(found.first())}")
    }

    private fun handleSetAlarm(request: ToolRequest, context: Context): ToolResponse {
        val hour = request.intParam("hour")
            ?: return ToolResponse(request.requestId, false, error = "hour required")
        val minute = request.intParam("minute")
            ?: return ToolResponse(request.requestId, false, error = "minute required")

        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            request.stringParam("message")?.let {
                putExtra(AlarmClock.EXTRA_MESSAGE, it)
            }
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        io.pixdroid.prefs.PixPrefs.applyPreferredApp(context, intent, io.pixdroid.prefs.PixPrefs.from(context).alarmPackage)

        return launchQuietly(request, context, intent, "Alarm set for %02d:%02d".format(hour, minute))
    }

    private fun handleSetTimer(request: ToolRequest, context: Context): ToolResponse {
        val duration = request.intParam("duration_seconds")
            ?: return ToolResponse(request.requestId, false, error = "duration_seconds required")

        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, duration)
            request.stringParam("message")?.let {
                putExtra(AlarmClock.EXTRA_MESSAGE, it)
            }
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        io.pixdroid.prefs.PixPrefs.applyPreferredApp(context, intent, io.pixdroid.prefs.PixPrefs.from(context).alarmPackage)

        return launchQuietly(request, context, intent, "Timer set for $duration seconds")
    }

    private fun handleDismissAlarm(request: ToolRequest, context: Context): ToolResponse {
        val intent = Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchActivity(request, context, intent, "Alarm dismissed")
    }

    private fun handleShowAlarms(request: ToolRequest, context: Context): ToolResponse {
        val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchActivity(request, context, intent, "Showing alarms")
    }

    /**
     * Setting an alarm/timer must not leave the clock app on screen. Some clock apps ignore
     * EXTRA_SKIP_UI; if PixDroid was visible and the clock took over, bring PixDroid back.
     */
    private fun launchQuietly(request: ToolRequest, context: Context, intent: Intent, message: String): ToolResponse {
        val wasVisible = AppForeground.visible
        val response = launchActivity(request, context, intent, message)
        if (response.success && wasVisible) {
            Handler(Looper.getMainLooper()).postDelayed({
                if (!AppForeground.visible) {
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                        )
                    }
                }
            }, 900)
        }
        return response
    }
}
