package io.pixdroid.backend.loader

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import io.pixdroid.backend.api.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.android.inject

class GatewayService : LifecycleService() {

    private val processManager: GatewayProcessManager by inject()
    private lateinit var serviceScope: CoroutineScope

    override fun onCreate() {
        super.onCreate()
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }

    @android.annotation.SuppressLint("InlinedApi")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_PAUSE -> {
                serviceScope.launch {
                    processManager.stop()
                    updateNotification(running = false)
                }
            }
            ACTION_REFRESH -> updateNotification(running = processManager.state.value != io.pixdroid.backend.api.BackendState.STOPPED)
            ACTION_RESUME -> {
                serviceScope.launch {
                    processManager.start()
                    updateNotification(running = true)
                }
            }
            else -> {
                updateNotification(running = true)
                serviceScope.launch { processManager.start() }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        runBlocking { processManager.stop() }
        serviceScope.cancel()
        super.onDestroy()
    }

    @android.annotation.SuppressLint("InlinedApi")
    private fun updateNotification(running: Boolean) {
        // Always go foreground first: a startForegroundService caller requires it. Without a notification
        // we leave again at once, before Android has shown anything.
        runCatching {
            startForeground(NOTIFICATION_ID, buildNotification(running), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        }
        if (io.pixdroid.backend.api.BackendNotificationPrefs.withoutNotification(this)) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun buildNotification(running: Boolean): Notification {
        val actionIntent = Intent(this, GatewayService::class.java).apply {
            action = if (running) ACTION_PAUSE else ACTION_RESUME
        }
        val pendingIntent = PendingIntent.getService(
            this, 0, actionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actionLabel = if (running) "Pause" else "Resume"
        val actionIcon = if (running) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val contentText = if (running) "Backend running" else "Backend paused"

        val visible = io.pixdroid.backend.api.BackendNotificationPrefs.isVisible(this)
        ensureChannels()
        val b = NotificationCompat.Builder(this, if (visible) CHANNEL_ID else QUIET_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
        if (visible) {
            // Debug view: full details and the pause button.
            b.setContentTitle("PixDroid").setContentText(contentText)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(actionIcon, actionLabel, pendingIntent)
        } else {
            // Android requires a notification for a background service; keep it silent, minimal and
            // off the lock screen. It sits in the collapsed "silent" section.
            b.setContentTitle("PixDroid").setPriority(NotificationCompat.PRIORITY_MIN)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setSilent(true)
        }
        return b.build()
    }

    private fun ensureChannels() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.createNotificationChannel(
            android.app.NotificationChannel(QUIET_CHANNEL_ID, "Background service (quiet)", android.app.NotificationManager.IMPORTANCE_MIN)
                .apply { setShowBadge(false); lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET }
        )
        nm.createNotificationChannel(
            android.app.NotificationChannel(CHANNEL_ID, "Background service (debug)", android.app.NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) }
        )
    }

    companion object {
        private const val NOTIFICATION_ID = 2002
        private const val CHANNEL_ID = "pixdroid_gateway"
        const val ACTION_PAUSE = "io.pixdroid.backend.loader.ACTION_PAUSE"
        const val ACTION_RESUME = "io.pixdroid.backend.loader.ACTION_RESUME"
        private const val QUIET_CHANNEL_ID = "pixdroid_gateway_quiet"
        const val ACTION_REFRESH = io.pixdroid.backend.api.BackendNotificationPrefs.ACTION_REFRESH
    }
}
