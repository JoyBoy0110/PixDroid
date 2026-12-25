package io.pixdroid.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.pixdroid.core.data.local.dao.MessageDao
import io.pixdroid.core.data.mapper.MessageMapper
import io.pixdroid.core.data.remote.dto.WsOutgoing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class AgentMessageReceiver : BroadcastReceiver(), KoinComponent {

    private val messageDao: MessageDao by inject()
    private val conversationDao: io.pixdroid.core.data.local.dao.ConversationDao by inject()
    private val scope: CoroutineScope by inject()
    private val json = Json { ignoreUnknownKeys = true }

    override fun onReceive(context: Context, intent: Intent) {
        val messageJson = intent.getStringExtra("message") ?: return

        Log.d(TAG, "Received broadcast message: ${messageJson.take(100)}")

        val pendingResult = goAsync()

        try {
            val msg = json.decodeFromString<WsOutgoing>(messageJson)

            // Only real messages: a tool call must never show up as a chat bubble.
            if (!msg.isChatMessage) {
                pendingResult.finish()
                return
            }

            // Save to DB then finish
            scope.launch {
                try {
                    // Deliver into the chat the agent named, else the most recently used chat.
                    val now = System.currentTimeMillis()
                    val target = msg.conversation?.takeIf { it.isNotEmpty() }
                        ?: conversationDao.mostRecent()?.id
                        ?: "default"
                    conversationDao.insertIfAbsent(
                        io.pixdroid.core.data.local.entity.ConversationEntity(
                            target, if (target == "daily-review") "Daily brief" else "", false, now, now
                        )
                    )
                    messageDao.insert(MessageMapper.toEntity(msg, target))
                    conversationDao.touch(target, now)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to insert message to DB", e)
                } finally {
                    pendingResult.finish()
                }
            }

            // Show notification (synchronous, safe to call here)
            NotificationHelper.showMessageNotification(context, msg.content)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to process broadcast message", e)
            pendingResult.finish()
        }
    }

    companion object {
        private const val TAG = "AgentMessageReceiver"
        const val ACTION = "io.pixdroid.AGENT_MESSAGE"
    }
}
