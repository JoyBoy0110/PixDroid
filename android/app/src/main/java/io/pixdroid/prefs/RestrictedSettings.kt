package io.pixdroid.prefs

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Android 13+ blocks Accessibility (and Notification access) for apps installed from an APK file until the
 * user chooses "Allow restricted settings" in App info. The toggle then looks greyed out or shows
 * "App was denied access". This detects that state and opens the right screen.
 */
object RestrictedSettings {
    /** True when Android is currently blocking this app's sensitive permissions. */
    fun isRestricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        return runCatching {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            @Suppress("DEPRECATION")
            val mode = ops.checkOpNoThrow("android:access_restricted_settings", android.os.Process.myUid(), context.packageName)
            mode != AppOpsManager.MODE_ALLOWED && mode != AppOpsManager.MODE_DEFAULT
        }.getOrDefault(false)
    }

    /** The App info screen of this app, where the three-dot menu has "Allow restricted settings". */
    fun appInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    const val STEPS = "Open App info, tap the three dots at the top right, choose 'Allow restricted settings', then turn PixDroid on in Accessibility."

    /** Opens the screen that fixes it: App info if restricted, otherwise the Accessibility list. */
    fun openFix(context: Context): Boolean {
        val restricted = isRestricted(context)
        val intent = if (restricted) appInfoIntent(context)
        else Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
        return restricted
    }
}
