package io.pixdroid.backend.api

import android.content.Context
import android.content.Intent

/** Whether the detailed backend notification is shown (a debug aid, off by default). */
object BackendNotificationPrefs {
    private const val PREFS = "pix_debug"
    private const val KEY_SHOW = "show_backend_notification"
    const val ACTION_REFRESH = "io.pixdroid.backend.loader.ACTION_REFRESH"

    fun isVisible(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SHOW, false)

    /** Saves the choice and, if the backend service is running, asks it to redraw. */
    fun setVisible(context: Context, show: Boolean, serviceClassName: String = "io.pixdroid.backend.loader.GatewayService") {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SHOW, show).apply()
        runCatching {
            context.startService(Intent().setClassName(context.packageName, serviceClassName).setAction(ACTION_REFRESH))
        }
    }
}
