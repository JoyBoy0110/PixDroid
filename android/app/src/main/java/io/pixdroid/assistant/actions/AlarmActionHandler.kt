package io.pixdroid.assistant.actions

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import io.pixdroid.AppForeground
import io.pixdroid.MainActivity
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse

class AlarmActionHandler : ActionHandler {
    override val supportedActions = setOf("set_alarm", "set_timer", "dismiss_alarm", "show_alarms")

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        return when (request.action) {
            "set_alarm" -> handleSetAlarm(request, context)
            "set_timer" -> handleSetTimer(request, context)
            "dismiss_alarm" -> handleDismissAlarm(request, context)
            "show_alarms" -> handleShowAlarms(request, context)
            else -> ToolResponse(request.requestId, false, error = "Unknown alarm action: ${request.action}")
        }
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
