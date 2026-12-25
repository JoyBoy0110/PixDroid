package io.pixdroid.core.data.repository

import android.util.Log
import io.pixdroid.core.data.local.ImageFileStorage
import io.pixdroid.core.data.local.dao.ConversationDao
import io.pixdroid.core.data.local.dao.MessageDao
import io.pixdroid.core.data.local.entity.ConversationEntity
import io.pixdroid.core.domain.model.Conversation
import io.pixdroid.core.data.mapper.MessageMapper
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.WsIncoming
import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.domain.model.ImageAttachment
import io.pixdroid.core.domain.model.MessageStatus
import io.pixdroid.core.domain.repository.ChatRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

class ChatRepositoryImpl(
    private val webSocketClient: WebSocketClient,
    private val messageDao: MessageDao,
    private val conversationDao: ConversationDao,
    private val scope: CoroutineScope,
    private val imageFileStorage: ImageFileStorage
) : ChatRepository {

    private val json = Json { ignoreUnknownKeys = true }
    var onToolRequest: (suspend (ToolRequest) -> String)? = null

    private val _displayLimit = MutableStateFlow(INITIAL_LOAD_COUNT)
    private val _statusLabel = MutableStateFlow<String?>(null)
    private val _thoughts = MutableStateFlow<List<String>>(emptyList())
    // Steps of the work per chat, kept until the answer arrives and takes them.
    private val pendingThoughts = java.util.concurrent.ConcurrentHashMap<String, MutableList<String>>()
    private val thoughtStart = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val _streamingText = MutableStateFlow("")

    private val _currentConversationId = MutableStateFlow(Conversation.DEFAULT_ID)
    override val currentConversationId: StateFlow<String> = _currentConversationId.asStateFlow()

    override val conversations: StateFlow<List<Conversation>> =
        conversationDao.observeAll()
            .map { list -> list.map { Conversation(it.id, it.title, it.pinned, it.updatedAt) } }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    @Suppress("OPT_IN_USAGE")
    override val messages: StateFlow<List<ChatMessage>> =
        combine(_currentConversationId, _displayLimit) { id, limit -> id to limit }
            .flatMapLatest { (id, limit) ->
                messageDao.getRecentMessages(id, limit)
            }.map { entities ->
            entities.map { MessageMapper.toDomain(it) }
        }.stateIn(scope, SharingStarted.Lazily, emptyList())

    override val connectionState: StateFlow<ConnectionState> = webSocketClient.connectionState

    override val statusLabel: StateFlow<String?> = _statusLabel.asStateFlow()

    override val thoughts: StateFlow<List<String>> = _thoughts.asStateFlow()

    override val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    init {
        scope.launch {
            // Start in the chat used last (or create the first one).
            try {
                val last = conversationDao.mostRecent()
                if (last != null && last.id.isNotBlank()) {
                    _currentConversationId.value = last.id
                } else {
                    ensureConversation(Conversation.DEFAULT_ID, "")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not pick the last chat", e)
            }
        }
        scope.launch {
            webSocketClient.incomingMessages.collect { dto ->
                // Progress for a chat that is not on screen is ignored.
                val forCurrent = dto.conversation.isNullOrEmpty() || dto.conversation == _currentConversationId.value
                when (dto.type) {
                    "status" -> if (forCurrent) _statusLabel.value = dto.content
                    "status_end" -> if (forCurrent) _statusLabel.value = null
                    "thought" -> {
                        val key = dto.conversation?.takeIf { it.isNotEmpty() } ?: _currentConversationId.value
                        val list = pendingThoughts.getOrPut(key) { mutableListOf() }
                        if (list.isEmpty()) thoughtStart[key] = System.currentTimeMillis()
                        if (list.size < MAX_THOUGHTS) list.add(dto.content)
                        if (key == _currentConversationId.value) _thoughts.value = list.toList()
                    }
                    "delta" -> if (forCurrent) {
                        _statusLabel.value = null
                        _streamingText.value += dto.content
                    }
                    "delta_end" -> if (forCurrent) _streamingText.value = ""
                    "tool_request" -> handleToolRequest(dto.content)
                    "exit", "setup_required" -> { /* ignored in chat mode */ }
                    else -> {
                        val target = dto.conversation?.takeIf { it.isNotEmpty() } ?: _currentConversationId.value
                        if (target == _currentConversationId.value) {
                            _statusLabel.value = null
                            _streamingText.value = ""
                        }
                        ensureConversation(
                            target,
                            when (target) { Conversation.DAILY_REVIEW_ID -> "Daily brief"; "routines" -> "Routines"; else -> "" }
                        )
                        val steps = pendingThoughts.remove(target).orEmpty()
                        val took = thoughtStart.remove(target)?.let { System.currentTimeMillis() - it } ?: 0L
                        if (target == _currentConversationId.value) _thoughts.value = emptyList()
                        messageDao.insert(MessageMapper.toEntity(dto, target, steps, if (steps.isEmpty()) 0L else took))
                        conversationDao.touch(target, System.currentTimeMillis())
                    }
                }
            }
        }
    }

    override suspend fun sendMessage(text: String, images: List<ImageAttachment>, inputMode: String?) {
        val results = images.map { imageFileStorage.saveFromUri(it.uri) }
        val conversationId = _currentConversationId.value
        pendingThoughts.remove(conversationId); thoughtStart.remove(conversationId); _thoughts.value = emptyList()
        ensureConversation(conversationId, "")
        val entity = MessageMapper.toEntity(text, results.map { it.imageData }, MessageStatus.SENDING, conversationId)
        messageDao.insert(entity)
        val existing = conversationDao.get(conversationId)
        if (existing != null && existing.title.isEmpty() && text.isNotBlank()) {
            conversationDao.rename(conversationId, Conversation.titleFrom(text))
        }
        conversationDao.touch(conversationId, System.currentTimeMillis())
        val wsDto = MessageMapper.toWsIncoming(text, results.map { it.base64 }, inputMode, conversationId)
        val success = webSocketClient.send(wsDto)
        messageDao.update(entity.copy(status = if (success) MessageStatus.SENT.name else MessageStatus.FAILED.name))
    }

    override suspend fun stopGenerating() {
        webSocketClient.send(WsIncoming(content = "", type = "stop", conversation = _currentConversationId.value))
    }

    private suspend fun ensureConversation(id: String, title: String) {
        val now = System.currentTimeMillis()
        conversationDao.insertIfAbsent(ConversationEntity(id, title, false, now, now))
    }

    override fun selectConversation(id: String) {
        if (id == _currentConversationId.value) return
        _statusLabel.value = null
        _streamingText.value = ""
        _displayLimit.value = INITIAL_LOAD_COUNT
        _thoughts.value = pendingThoughts[id]?.toList().orEmpty()
        _currentConversationId.value = id
    }

    override suspend fun createConversation(): String {
        // Reuse an empty untitled chat instead of piling up blank ones.
        val reusable = conversations.value.firstOrNull { it.title.isEmpty() && it.id != Conversation.DAILY_REVIEW_ID }
        val id = reusable?.id ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16).also {
            ensureConversation(it, "")
        }
        selectConversation(id)
        return id
    }

    override suspend fun renameConversation(id: String, title: String) {
        conversationDao.rename(id, title.trim().take(Conversation.MAX_TITLE))
    }

    override suspend fun setConversationPinned(id: String, pinned: Boolean) {
        conversationDao.setPinned(id, pinned)
    }

    override suspend fun deleteConversation(id: String) {
        val pictures = messageDao.imagePathLists(id).flatMap { MessageMapper.imagePaths(it) }
        messageDao.deleteConversation(id)
        conversationDao.delete(id)
        pictures.forEach { java.io.File(it).delete() }
        if (_currentConversationId.value == id) {
            val next = conversationDao.mostRecent()?.id
            if (next != null) {
                selectConversation(next)
            } else {
                ensureConversation(Conversation.DEFAULT_ID, "")
                selectConversation(Conversation.DEFAULT_ID)
            }
        }
    }

    override suspend fun conversationsContaining(query: String): Set<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptySet()
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return messageDao.conversationsMatching("%$escaped%").toSet()
    }

    override fun loadMore() {
        _displayLimit.update { it + PAGE_SIZE }
    }

    override fun connect() {
        webSocketClient.connect()
    }

    override fun disconnect() {
        webSocketClient.disconnect()
    }

    private fun handleToolRequest(content: String) {
        scope.launch {
            try {
                val request = json.decodeFromString<ToolRequest>(content)
                val callback = onToolRequest
                val resultContent = if (callback != null) {
                    callback(request)
                } else {
                    "tool request handler not configured"
                }
                val response = WsIncoming(
                    content = resultContent,
                    type = "tool_response",
                    requestId = request.requestId
                )
                webSocketClient.send(response)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle tool request", e)
            }
        }
    }

    companion object {
        private const val TAG = "ChatRepositoryImpl"
        private const val MAX_THOUGHTS = 40
        const val INITIAL_LOAD_COUNT = 50
        const val PAGE_SIZE = 30
    }
}
