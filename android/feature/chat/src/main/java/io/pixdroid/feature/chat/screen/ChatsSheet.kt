package io.pixdroid.feature.chat.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.pixdroid.core.domain.model.Conversation
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.R
import java.text.DateFormat
import java.util.Date

/** Which chats to show for a search: all of them when there is no search, else title or message matches. */
internal fun filterChats(
    chats: List<Conversation>,
    query: String,
    messageMatches: Set<String>?,
    untitled: String
): List<Conversation> {
    val q = query.trim()
    if (q.isEmpty()) return chats
    return chats.filter {
        val shown = it.title.ifEmpty { untitled }
        shown.contains(q, ignoreCase = true) || (messageMatches?.contains(it.id) == true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsSheet(
    chats: List<Conversation>,
    currentId: String,
    messageMatches: Set<String>?,
    onSearch: (String) -> Unit,
    onNew: () -> Unit,
    onSelect: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onPin: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val untitled = stringResource(R.string.chats_untitled)
    var query by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Conversation?>(null) }
    var deleting by remember { mutableStateOf<Conversation?>(null) }
    val shown = filterChats(chats, query, messageMatches, untitled)
    val dateFmt = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringResource(R.string.chats_title), style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Button(onClick = { onNew(); onDismiss() }) { Text(stringResource(R.string.chats_new)) }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; onSearch(it) },
                label = { Text(stringResource(R.string.chats_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            if (shown.isEmpty()) {
                Text(stringResource(R.string.chats_empty), color = TextSecondary, modifier = Modifier.padding(16.dp))
            }
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(shown, key = { it.id }) { chat ->
                    Column(
                        Modifier.fillMaxWidth()
                            .clickable { onSelect(chat.id); onDismiss() }
                            .padding(vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (chat.pinned) Text("\uD83D\uDCCC ", color = NeonCyan)
                            Text(
                                chat.title.ifEmpty { untitled },
                                color = if (chat.id == currentId) NeonCyan else TextPrimary,
                                fontWeight = if (chat.id == currentId) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                dateFmt.format(Date(chat.updatedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { onPin(chat.id, !chat.pinned) }) {
                                Text(stringResource(if (chat.pinned) R.string.chats_unpin else R.string.chats_pin))
                            }
                            TextButton(onClick = { renaming = chat }) { Text(stringResource(R.string.chats_rename)) }
                            TextButton(onClick = { deleting = chat }) { Text(stringResource(R.string.chats_delete)) }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }

    renaming?.let { chat ->
        var text by remember(chat.id) { mutableStateOf(chat.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.chats_rename)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(Conversation.MAX_TITLE) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = { onRename(chat.id, text); renaming = null }) { Text(stringResource(R.string.chats_save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.chats_cancel)) } }
        )
    }
    deleting?.let { chat ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.chats_delete_title)) },
            text = { Text(stringResource(R.string.chats_delete_body, chat.title.ifEmpty { untitled })) },
            confirmButton = {
                TextButton(onClick = { onDelete(chat.id); deleting = null }) { Text(stringResource(R.string.chats_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.chats_cancel)) } }
        )
    }
}
