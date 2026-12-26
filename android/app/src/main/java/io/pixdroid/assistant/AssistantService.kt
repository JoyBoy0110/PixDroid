package io.pixdroid.assistant

import android.Manifest
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.ktor.client.HttpClient
import io.pixdroid.PermissionRequestActivity
import io.pixdroid.backend.api.R
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.repository.AssistantConnectionImpl
import io.pixdroid.core.domain.repository.AssistantConnection
import io.pixdroid.core.ui.theme.PixDroidTheme
import io.pixdroid.feature.chat.assistant.AssistantManager
import io.pixdroid.feature.chat.voice.CameraCaptureManager
import io.pixdroid.feature.chat.voice.ScreenCaptureManager
import io.pixdroid.feature.chat.voice.ScreenshotSource
import io.pixdroid.feature.chat.voice.SpeechRecognizerWrapper
import io.pixdroid.feature.chat.voice.TextToSpeechWrapper
import io.pixdroid.receiver.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

class AssistantService : LifecycleService(), SavedStateRegistryOwner {

    private val httpClient: HttpClient by inject()
    // Shared with the app: already started, so the first answer is not silent.
    private val ttsWrapper: TextToSpeechWrapper by inject()
    private val screenshotSource: ScreenshotSource by inject()
    private val deviceController: DeviceController by inject()

    private lateinit var serviceScope: CoroutineScope
    private lateinit var connection: AssistantConnection
    private lateinit var assistantManager: AssistantManager
    private lateinit var toolRequestHandler: ToolRequestHandler
    private lateinit var sttWrapper: SpeechRecognizerWrapper
    private lateinit var cameraCaptureManager: CameraCaptureManager
    private lateinit var screenCaptureManager: ScreenCaptureManager

    private var showAccessibilityGuide by mutableStateOf(false)
    private var overlayAtTop by mutableStateOf(false)
    private var overlayView: View? = null
    private val windowManager by lazy { getSystemService(WINDOW_SERVICE) as WindowManager }

    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val permission = intent.getStringExtra(PermissionRequestActivity.EXTRA_PERMISSION)
            val granted = intent.getBooleanExtra(PermissionRequestActivity.EXTRA_GRANTED, false)
            if (permission == Manifest.permission.CAMERA && granted) {
                startForeground(NOTIFICATION_ID, buildNotification(), computeForegroundTypes())
                assistantManager.toggleCamera()
            }
        }
    }

    override fun onCreate() {
        savedStateRegistryController.performAttach()
        savedStateRegistryController.performRestore(null)
        super.onCreate()

        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        connection = AssistantConnectionImpl(httpClient, applicationContext)

        toolRequestHandler = ToolRequestHandler(
            context = applicationContext,
            deviceController = deviceController,
            screenshotSource = screenshotSource,
            setOverlayVisibility = { visible -> setOverlayVisible(visible) },
            onAccessibilityNeeded = { showAccessibilityGuide = true }
        )
        (connection as AssistantConnectionImpl).onToolRequest = { request ->
            val response = toolRequestHandler.handle(request)
            if (response.success) {
                response.result ?: ""
            } else {
                response.error ?: "unknown error"
            }
        }
        (connection as AssistantConnectionImpl).onExit = { farewell ->
            handleExitCommand(farewell)
        }

        sttWrapper = SpeechRecognizerWrapper(this)
        cameraCaptureManager = CameraCaptureManager(this)
        screenCaptureManager = ScreenCaptureManager(screenshotSource, applicationContext) { visible ->
            setOverlayVisible(visible)
        }

        assistantManager = AssistantManager(
            sttWrapper = sttWrapper,
            ttsWrapper = ttsWrapper,
            connection = connection,
            cameraCaptureManager = cameraCaptureManager,
            screenCaptureManager = screenCaptureManager,
            contentResolver = contentResolver
        )

        ContextCompat.registerReceiver(
            this,
            permissionReceiver,
            IntentFilter(PermissionRequestActivity.ACTION_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!android.provider.Settings.canDrawOverlays(this)) {
            // Adding the overlay without this permission throws and would crash the app.
            io.pixdroid.AppLog.add("assist", "cannot show the overlay: 'Display over other apps' is not allowed for PixDroid")
            stopSelf()
            return START_NOT_STICKY
        }
        running = true

        try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                computeForegroundTypes()
            )
        } catch (e: Exception) {
            // Android 14+ refuses a microphone service started from the background (wake word while the
            // screen is off or another app is open). Never crash: say so and ask for a tap instead.
            io.pixdroid.AppLog.error("assist", e)
            try {
                startForeground(NOTIFICATION_ID, buildNotification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } catch (_: Exception) {}
            offerTapToOpen()
            shutdown()
            return START_NOT_STICKY
        }

        // Asked again while already on screen: listen, without a second window or set of collectors.
        if (overlayView != null) {
            if (intent?.getBooleanExtra(EXTRA_LISTEN, true) != false) assistantManager.requestListen()
            return START_NOT_STICKY
        }

        // Resolve wsUrl from the main WebSocketClient
        val mainWsClient: WebSocketClient by inject()
        connection.connect(mainWsClient.wsUrl)

        try {
            addOverlay()
        } catch (t: Throwable) {
            io.pixdroid.AppLog.add("assist", "overlay failed: ${t.javaClass.simpleName}: ${t.message}")
            shutdown()
            return START_NOT_STICKY
        }
        io.pixdroid.AppLog.add("assist", "assistant overlay shown")
        // Assistant-mode trail for Preferences → Debug → App events.
        serviceScope.launch {
            var lastPhase: io.pixdroid.core.domain.model.VoicePhase? = null
            var lastHeard = ""
            var lastError: String? = null
            assistantManager.state.collect { s ->
                if (s.phase != lastPhase) {
                    lastPhase = s.phase
                    io.pixdroid.AppLog.add("assist", "phase=${s.phase}" + (s.statusText?.let { " status=$it" } ?: ""))
                }
                if (s.recognizedText.isNotBlank() && s.recognizedText != lastHeard) {
                    lastHeard = s.recognizedText
                    if (s.phase != io.pixdroid.core.domain.model.VoicePhase.LISTENING) {
                        // Not the words themselves: this log goes into shared debug reports.
                        io.pixdroid.AppLog.add("assist", "heard ${s.recognizedText.length} characters")
                    }
                }
                if (s.errorMessage != null && s.errorMessage != lastError) {
                    lastError = s.errorMessage
                    io.pixdroid.AppLog.add("assist", "error: ${s.errorMessage}")
                }
            }
        }
        // The style decides how the microphone and the answers behave (see Preferences → Assistant overlay).
        val prefs = io.pixdroid.prefs.PixPrefs.from(this)
        val chatStyle = prefs.overlayStyle == "chat"
        assistantManager.keepListening = when (prefs.overlayMic) {
            "tap" -> false
            "listen" -> true
            else -> !chatStyle
        }
        assistantManager.listenOnOpen = intent?.getBooleanExtra(EXTRA_LISTEN, true) ?: true
        assistantManager.speakMode = prefs.overlaySpeak
        assistantManager.replyMode = if (chatStyle) "text" else "assistant"
        assistantManager.speechLimit = if (chatStyle) 320 else Int.MAX_VALUE
        assistantManager.onLocalCommand = { cmd ->
            when (cmd) {
                io.pixdroid.feature.chat.assistant.LocalCommands.Command.OpenChat -> {
                    io.pixdroid.AppLog.add("assist", "local command: open chat (no model used)")
                    openChat()
                    true
                }
                io.pixdroid.feature.chat.assistant.LocalCommands.Command.Close -> {
                    io.pixdroid.AppLog.add("assist", "local command: close (no model used)")
                    shutdown()
                    true
                }
            }
        }
        assistantManager.start(serviceScope)

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        io.pixdroid.AppLog.add("assist", "assistant closed")
        running = false
        unregisterReceiver(permissionReceiver)
        removeOverlay()
        assistantManager.destroy()
        ttsWrapper.stop()
        connection.disconnect()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    private fun handleCameraToggle() {
        if (assistantManager.state.value.isCameraActive) {
            assistantManager.toggleCamera()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startForeground(NOTIFICATION_ID, buildNotification(), computeForegroundTypes())
            assistantManager.toggleCamera()
        } else {
            startActivity(PermissionRequestActivity.intent(this, Manifest.permission.CAMERA))
        }
    }

    private fun handleScreenCaptureToggle() {
        if (assistantManager.state.value.isScreenCaptureActive) {
            assistantManager.toggleScreenCapture()
            return
        }
        if (screenCaptureManager.isAvailable) {
            // Turn off camera first if active
            if (assistantManager.state.value.isCameraActive) {
                assistantManager.toggleCamera()
            }
            assistantManager.toggleScreenCapture()
        } else {
            showAccessibilityGuide = true
        }
    }

    /** Full-screen/heads-up notification that opens the assistant from a visible screen, which is allowed. */
    private fun offerTapToOpen() {
        runCatching {
            val open = android.app.PendingIntent.getActivity(
                this, 0,
                Intent(this, AssistantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(this, NotificationHelper.ASSISTANT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("PixDroid heard you")
                .setContentText("Tap to talk")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setFullScreenIntent(open, true)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            getSystemService(android.app.NotificationManager::class.java).notify(NOTIFICATION_ID + 7, n)
        }
    }

    /** Opens the full chat app (so the answer can be continued there) and closes the overlay. */
    private fun openChat() {
        io.pixdroid.AppLog.add("overlay", "open chat requested")
        try {
            startActivity(
                Intent(this, io.pixdroid.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            )
        } catch (e: Exception) {
            io.pixdroid.AppLog.error("overlay", e)
        }
        shutdown()
    }

    private fun shutdown() {
        io.pixdroid.AppLog.add("overlay", "shutdown requested")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun handleExitCommand(farewell: String?) {
        if (!farewell.isNullOrBlank()) {
            serviceScope.launch {
                ttsWrapper.speak(farewell)
                shutdown()
            }
        } else {
            shutdown()
        }
    }

    private fun moveOverlayTo(top: Boolean) {
        val view = overlayView ?: return
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        lp.gravity = if (top) Gravity.TOP else Gravity.BOTTOM
        windowManager.updateViewLayout(view, lp)
        overlayAtTop = top
    }

    private fun setOverlayVisible(visible: Boolean) {
        val view = overlayView ?: return
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        if (visible) {
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            view.visibility = View.VISIBLE
        } else {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            view.visibility = View.INVISIBLE
        }
        windowManager.updateViewLayout(view, lp)
    }

    private fun addOverlay() {
        if (overlayView != null) return
        io.pixdroid.AppLog.add("overlay", "add overlay (top=$overlayAtTop)")


        val chatStyle = io.pixdroid.prefs.PixPrefs.from(this).overlayStyle == "chat"
        // The chat panel needs a window that can take keyboard focus; the character never does.
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            if (chatStyle) WindowManager.LayoutParams.WRAP_CONTENT else (380 * resources.displayMetrics.density).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                (if (chatStyle) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = if (overlayAtTop && !chatStyle) Gravity.TOP else Gravity.BOTTOM
            if (chatStyle) softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val wrapper = object : FrameLayout(this@AssistantService) {
            // The window has a fixed size so it never jumps; only the character and its card take touches.
            @Volatile var contentRect = android.graphics.Rect(0, Int.MAX_VALUE, 0, Int.MAX_VALUE)
            private var gestureInContent = false
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    gestureInContent = contentRect.contains(ev.x.toInt(), ev.y.toInt())
                }
                if (!gestureInContent) return false
                return super.dispatchTouchEvent(ev)
            }

            // Back closes the chat panel (when the keyboard is up, the keyboard takes the first Back).
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                if (chatStyle && event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                    if (event.action == android.view.KeyEvent.ACTION_UP) shutdown()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }

        wrapper.setViewTreeLifecycleOwner(this)
        wrapper.setViewTreeSavedStateRegistryOwner(this)

        ComposeView(this).apply {
            setContent {
                PixDroidTheme {
                    val state by assistantManager.state.collectAsState()
                    val trackContent = Modifier.onGloballyPositioned { c ->
                        val p = c.positionInWindow()
                        wrapper.contentRect = android.graphics.Rect(
                            p.x.toInt(), p.y.toInt(), (p.x + c.size.width).toInt(), (p.y + c.size.height).toInt()
                        )
                    }
                    if (chatStyle) {
                        io.pixdroid.feature.chat.assistant.PixAssistantPanel(
                            state = state,
                            onClose = { shutdown() },
                            onOpenChat = { openChat() },
                            onSend = { assistantManager.submitText(it) },
                            onMic = { assistantManager.requestListen() },
                            onStopListening = { assistantManager.stopListening() },
                            onInterrupt = { assistantManager.interrupt() },
                            onCameraToggle = { handleCameraToggle() },
                            onScreenCaptureToggle = { handleScreenCaptureToggle() },
                            cameraCaptureManager = cameraCaptureManager,
                            modifier = trackContent,
                        )
                    } else Box(
                        modifier = Modifier.fillMaxSize().padding(bottom = 8.dp, top = 8.dp),
                        contentAlignment = if (overlayAtTop) Alignment.TopCenter else Alignment.BottomCenter
                    ) {
                        io.pixdroid.feature.chat.assistant.PixAssistantOverlay(
                            state = state,
                            isAtTop = overlayAtTop,
                            onClose = { shutdown() },
                            onOpenChat = { openChat() },
                            onInterrupt = { assistantManager.interrupt() },
                            onListeningPauseToggle = { assistantManager.toggleListeningPause() },
                            onPositionChange = { top -> moveOverlayTo(top) },
                            onCameraToggle = { handleCameraToggle() },
                            onScreenCaptureToggle = { handleScreenCaptureToggle() },
                            cameraCaptureManager = cameraCaptureManager,
                            modifier = Modifier.onGloballyPositioned { c ->
                                val p = c.positionInWindow()
                                wrapper.contentRect = android.graphics.Rect(
                                    p.x.toInt(), p.y.toInt(), (p.x + c.size.width).toInt(), (p.y + c.size.height).toInt()
                                )
                            },
                        )
                    }

                    if (showAccessibilityGuide) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { showAccessibilityGuide = false },
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = MaterialTheme.shapes.extraLarge,
                                tonalElevation = 6.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {}
                            ) {
                                Column(modifier = Modifier.padding(24.dp)) {
                                    Text(
                                        text = getString(io.pixdroid.R.string.assistant_accessibility_title),
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                    Text(
                                        text = getString(io.pixdroid.R.string.assistant_accessibility_body),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(top = 16.dp)
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 24.dp),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(onClick = { showAccessibilityGuide = false }) {
                                            Text(getString(io.pixdroid.R.string.action_cancel))
                                        }
                                        TextButton(onClick = {
                                            showAccessibilityGuide = false
                                            io.pixdroid.prefs.RestrictedSettings.openFix(this@AssistantService)
                                        }) {
                                            Text(getString(io.pixdroid.R.string.assistant_accessibility_open_settings))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            wrapper.addView(this, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }

        try {
            windowManager.addView(wrapper, params)
            overlayView = wrapper
        } catch (e: Exception) {
            io.pixdroid.AppLog.error("overlay", e)
            stopSelf()
        }
    }

    private fun removeOverlay() {
        overlayView?.let {
            io.pixdroid.AppLog.add("overlay", "remove overlay")
            try { windowManager.removeView(it) } catch (e: Exception) { io.pixdroid.AppLog.error("overlay", e) }
            overlayView = null
        }
    }

    @android.annotation.SuppressLint("InlinedApi")
    private fun computeForegroundTypes(): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return types
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, NotificationHelper.ASSISTANT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("PixDroid Assistant")
            .setContentText(getString(io.pixdroid.R.string.assistant_notification_listening))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 2001

        /** Start extra: open the mic at once (wake word, side key) or wait for a tap or typing (tile). */
        const val EXTRA_LISTEN = "listen"

        /** True while the voice overlay is active (the wake-word service pauses its mic meanwhile). */
        @Volatile
        var running: Boolean = false
            private set
    }
}
