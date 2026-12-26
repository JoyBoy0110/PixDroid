package io.pixdroid.backend.api

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.voice.VoiceInteractionService

/** Whether the detailed backend notification is shown (a debug aid, off by default). */
object BackendNotificationPrefs {
    private const val PREFS = "pix_debug"
    private const val KEY_SHOW = "show_backend_notification"
    const val ACTION_REFRESH = "io.pixdroid.backend.loader.ACTION_REFRESH"

    fun isVisible(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SHOW, false)

    private const val KEY_WITHOUT = "without_notification"
    const val ASSISTANT_SERVICE = "io.pixdroid.assistant.PixInteractionService"

    /** The test switch is on and PixDroid is the running assistant, which keeps the app alive without a notification. */
    fun withoutNotification(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_WITHOUT, false) &&
            VoiceInteractionService.isActiveService(context, ComponentName(context.packageName, ASSISTANT_SERVICE))

    fun setWithoutNotification(context: Context, on: Boolean, serviceClassName: String = "io.pixdroid.backend.loader.GatewayService") {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_WITHOUT, false) == on) return
        prefs.edit().putBoolean(KEY_WITHOUT, on).apply()
        runCatching {
            context.startService(Intent().setClassName(context.packageName, serviceClassName).setAction(ACTION_REFRESH))
        }
    }

    /** Saves the choice and, if the backend service is running, asks it to redraw. */
    fun setVisible(context: Context, show: Boolean, serviceClassName: String = "io.pixdroid.backend.loader.GatewayService") {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SHOW, show).apply()
        runCatching {
            context.startService(Intent().setClassName(context.packageName, serviceClassName).setAction(ACTION_REFRESH))
        }
    }
}
