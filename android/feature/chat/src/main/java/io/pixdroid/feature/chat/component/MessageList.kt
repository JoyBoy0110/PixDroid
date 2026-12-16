package io.pixdroid.feature.chat.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.pixdroid.core.domain.model.ChatMessage

@Composable
fun MessageList(
    messages: List<ChatMessage>,
    listState: LazyListState,
    isLoadingMore: Boolean,
    streamingText: String = "",
    welcome: String? = null,
    onEdit: (String) -> Unit = {},
    onReuse: (String) -> Unit = {},
    ratings: Map<String, Int> = emptyMap(),
    onRate: (ChatMessage, Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        if (welcome != null && streamingText.isEmpty()) {
            item(key = "welcome") {
                MessageBubble(
                    message = ChatMessage(
                        id = "welcome",
                        content = welcome,
                        sender = io.pixdroid.core.domain.model.MessageSender.AGENT,
                        timestamp = 0L,
                        status = io.pixdroid.core.domain.model.MessageStatus.RECEIVED
                    ),
                    showMenu = false
                )
            }
        }
        if (streamingText.isNotEmpty()) {
            item(key = "streaming") {
                MessageBubble(
                    message = ChatMessage(
                        id = "streaming",
                        content = streamingText,
                        sender = io.pixdroid.core.domain.model.MessageSender.AGENT,
                        timestamp = 0L,
                        status = io.pixdroid.core.domain.model.MessageStatus.RECEIVED
                    ),
                    onEdit = {},
                    onReuse = {},
                    showMenu = false
                )
            }
        }
        val latestAgentId = messages.firstOrNull { it.sender != io.pixdroid.core.domain.model.MessageSender.USER }?.id
        items(
            items = messages,
            key = { it.id }
        ) { message ->
            MessageBubble(
                message = message,
                onEdit = onEdit,
                onReuse = onReuse,
                isLatest = message.id == latestAgentId,
                rating = ratings[message.id] ?: 0,
                onRate = { onRate(message, it) },
                modifier = Modifier.animateItem()
            )
        }
        if (isLoadingMore) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}
