package io.pixdroid.core.data.remote

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.data.remote.dto.WsOutgoing
import io.pixdroid.core.domain.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import android.content.Context


class WebSocketClient(
    private val client: HttpClient,
    private val scope: CoroutineScope,
    private val clientId: String,
    private val clientType: String = "main",
    private val context: Context
) {

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _setupRequired = MutableStateFlow(false)
    val setupRequired: StateFlow<Boolean> = _setupRequired.asStateFlow()

    private val _incomingMessages = MutableSharedFlow<WsOutgoing>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<WsOutgoing> = _incomingMessages.asSharedFlow()

    private var session: WebSocketSession? = null
    private var connectJob: Job? = null
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile var wsUrl: String = "ws://127.0.0.1:18793/ws"

    fun connect() {
        if (connectJob?.isActive == true) return
        connectJob = scope.launch {
            var retryDelay = INITIAL_DELAY
            while (isActive) {
                try {
                    _connectionState.value = ConnectionState.CONNECTING
                    _setupRequired.value = false
                    val currentWsUrl = wsUrl
                    val separator = if ('?' in currentWsUrl) '&' else '?'
                    val locale = context.resources.configuration.locales[0].language
                    val auth = if (gatewayKey.isEmpty() || "api_key=" in currentWsUrl) "" else "&api_key=${URLEncoder.encode(gatewayKey, "UTF-8")}"
                    val url = "${currentWsUrl}${separator}client_id=$clientId&client_type=$clientType&locale=$locale$auth"
                    client.webSocket(url) {
                        session = this
                        _connectionState.value = ConnectionState.CONNECTED
                        retryDelay = INITIAL_DELAY
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val text = frame.readText()
                                try {
                                    val msg = json.decodeFromString<WsOutgoing>(text)
                                    if (msg.type == "setup_required") {
                                        _setupRequired.value = true
                                    }
                                    _incomingMessages.emit(msg)
                                } catch (e: Exception) {
                                    Log.w(TAG, "Failed to parse WebSocket message", e)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "WebSocket connection error", e)
                }
                session = null
                _connectionState.value = ConnectionState.RECONNECTING
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(MAX_DELAY)
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        session = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    suspend fun send(dto: WsIncoming): Boolean {
        return try {
            // Right after a cold start the socket may still be opening: wait a moment instead of dropping the message.
            val open = session ?: withTimeoutOrNull(SEND_WAIT) {
                connectionState.first { it == ConnectionState.CONNECTED }
                session
            } ?: return false
            open.send(Frame.Text(json.encodeToString(dto)))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to send WebSocket message", e)
            false
        }
    }

    companion object {
        private const val TAG = "WebSocketClient"
        /** The chat socket accepts the gateway's key; set by the app from its settings, shared by every client. */
        @Volatile var gatewayKey: String = ""
        private const val INITIAL_DELAY = 250L
        private const val MAX_DELAY = 2000L // the backend is on this phone
        private const val SEND_WAIT = 3000L
    }
}
