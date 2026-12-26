package io.pixdroid

import android.app.Application
import android.util.Log
import io.pixdroid.backend.api.BackendLifecycle
import io.pixdroid.backend.api.BackendState
import io.pixdroid.backend.api.GatewaySettingsStore
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.backend.config.configModule
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.di.appModule
import io.pixdroid.di.flavorModule
import io.pixdroid.receiver.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import java.net.URLEncoder

class PixDroidApp : Application() {
    private var switched = false

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        // Before anything opens a database or a preference file.
        switched = io.pixdroid.account.UserSpace.of(base).applyPending()
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        io.pixdroid.feature.chat.voice.EarconMuter.recover(this)
        AppForeground.init(this)
        val koinApp = startKoin {
            androidContext(this@PixDroidApp)
            modules(appModule, flavorModule, configModule)
        }
        NotificationHelper.createNotificationChannel(this)
        // Before the backend starts. Termux runs it as another user, which the socket refuses.
        if (BuildConfig.FLAVOR == "embedded") io.pixdroid.google.GoogleAccount.serve(this)
        io.pixdroid.prefs.PixPrefs.from(this).applyTheme()
        io.pixdroid.prefs.PixPrefs.from(this).applyMascot()
        io.pixdroid.core.data.remote.PersonalitySource.provider =
            { io.pixdroid.prefs.PixPrefs.from(this).activePersonalityText() }

        io.pixdroid.core.data.remote.AssistantModeSource.provider = { io.pixdroid.modes.ModeEngine.active(this) }

        io.pixdroid.modes.ModeShortcuts.publish(this)

        io.pixdroid.core.domain.AssistantModeStatus.readAloud =
            { io.pixdroid.core.data.remote.AssistantModeSource.readAloud() }

        io.pixdroid.brief.BriefPopup.register(this)
        if (switched) {
            io.pixdroid.reminders.ReminderScheduler.rescheduleAll(this)
        }
        // Camera and screen captures are only needed until they are sent.
        Thread {
            val old = System.currentTimeMillis() - 24 * 3600_000L
            java.io.File(cacheDir, "images").listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        }.start()
        val koin = koinApp.koin
        val backendLifecycle: BackendLifecycle = koin.get()
        val settingsStore: GatewaySettingsStore = koin.get()
        val wsClient: WebSocketClient = koin.get()
        val configApiClient: ConfigApiClient = koin.get()
        val scope: CoroutineScope = koin.get()
        io.pixdroid.backend.api.BackendNotificationPrefs.setWithoutNotification(this, io.pixdroid.prefs.PixPrefs.from(this).wakeNoNotification)
        scope.launch { backendLifecycle.start() }
        // Wake-up stays on across reboots and updates: the microphone may only start while the app is visible.
        scope.launch {
            AppForeground.changes.collect { visible ->
                if (visible && !io.pixdroid.wake.WakeWordService.running && io.pixdroid.prefs.PixPrefs.from(this@PixDroidApp).wakeEnabled) {
                    io.pixdroid.wake.WakeWordService.start(this@PixDroidApp)
                }
            }
        }
        // Keep the mode in the chat title current, and a GPS fix fresh, while the app is on screen.
        scope.launch {
            while (true) {
                if (AppForeground.visible && io.pixdroid.modes.ModeEngine.inUse(this@PixDroidApp)) {
                    io.pixdroid.core.data.remote.AssistantModeSource.refresh()
                }
                kotlinx.coroutines.delay(MODE_REFRESH_MS)
            }
        }
        // Keep the home screen widgets in step: a new daily brief redraws the report widget.
        scope.launch {
            koin.get<io.pixdroid.core.data.local.dao.MessageDao>()
                .getRecentMessages(io.pixdroid.core.domain.model.Conversation.DAILY_REVIEW_ID, io.pixdroid.brief.BRIEF_SEARCH)
                .map { io.pixdroid.brief.latestBrief(it) }
                .distinctUntilChanged().collect { io.pixdroid.widget.PixDailyWidget.updateAll(this@PixDroidApp) }
        }
        // Save to Drive: shortly after chats change, and when the app comes to the front or leaves it.
        scope.launch {
            val db: io.pixdroid.core.data.local.AppDatabase = koin.get()
            kotlinx.coroutines.flow.merge(
                db.conversationDao().observeAll().debounce(SYNC_DELAY_MS),
                AppForeground.changes,
            ).collect {
                if (io.pixdroid.prefs.PixPrefs.from(this@PixDroidApp).saveToDrive) {
                    runCatching { io.pixdroid.account.DriveSync.sync(this@PixDroidApp, db) }
                        .onFailure { AppLog.add("Drive", "not saved: ${it.message}") }
                }
            }
        }
        // Replies that arrive over the socket while no screen is open still ring.
        scope.launch {
            wsClient.incomingMessages.collect {
                if (it.isChatMessage && !AppForeground.visible) NotificationHelper.showMessageNotification(this@PixDroidApp, it.content)
            }
        }
        scope.launch { settingsStore.settings.collect { WebSocketClient.gatewayKey = it.apiKey } }
        scope.launch {
            // Wait for backend to be running before connecting WebSocket
            combine(
                settingsStore.settings
                    .map { it.httpPort to it.apiKey }
                    .distinctUntilChanged(),
                backendLifecycle.state,
            ) { settings, state -> settings to state }
                .filter { (_, state) -> state == BackendState.RUNNING }
                .map { (settings, _) -> settings }
                .distinctUntilChanged()
                .collect {
                    // Fetch WS connection info from config API
                    val wsUrl = fetchWsUrl(configApiClient)
                    // The repository stores what arrives, so it must exist before the socket does:
                    // briefs and routines come in whether or not the chat screen was ever opened.
                    koin.get<io.pixdroid.core.domain.repository.ChatRepository>()
                    if (wsClient.wsUrl != wsUrl) {
                        wsClient.disconnect()
                        wsClient.wsUrl = wsUrl
                    }
                    wsClient.connect() // does nothing when already connected
                }
        }
    }

    private suspend fun fetchWsUrl(configApiClient: ConfigApiClient): String {
        return try {
            val cfg = configApiClient.getConfig()
            val ws = cfg["channels"]?.jsonObject?.get("websocket")?.jsonObject
            if (ws != null) {
                val host = ws["host"]?.jsonPrimitive?.content ?: "127.0.0.1"
                val port = ws["port"]?.jsonPrimitive?.content ?: "18793"
                val path = ws["path"]?.jsonPrimitive?.content ?: "/ws"
                val wsApiKey = ws["api_key"]?.jsonPrimitive?.content ?: ""
                buildString {
                    append("ws://$host:$port$path")
                    if (wsApiKey.isNotEmpty()) {
                        append("?api_key=${URLEncoder.encode(wsApiKey, "UTF-8")}")
                    }
                }
            } else {
                DEFAULT_WS_URL
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch WS config from API, using defaults", e)
            DEFAULT_WS_URL
        }
    }

    companion object {
        private const val TAG = "PixDroidApp"
        private const val SYNC_DELAY_MS = 10_000L
        private const val MODE_REFRESH_MS = 20_000L
        private const val DEFAULT_WS_URL = "ws://127.0.0.1:18793/ws"
    }
}
