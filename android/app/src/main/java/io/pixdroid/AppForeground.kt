package io.pixdroid

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** Tracks whether any PixDroid screen is visible, so actions can bring the app back after another app steals the screen. */
object AppForeground {
    @Volatile
    var visible: Boolean = false
        private set
    private var started = 0
    /** Told when the app comes to the front or leaves it. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun init(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                started++
                visible = true
                changes.value = true
            }

            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                visible = started > 0
                changes.value = visible
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
