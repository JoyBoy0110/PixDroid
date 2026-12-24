package io.pixdroid.feature.chat.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.R as LucideR
import androidx.compose.ui.res.stringResource
import io.pixdroid.feature.chat.R
import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.core.domain.model.MessageStatus
import io.pixdroid.core.domain.model.VoicePhase
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.feature.chat.component.MessageBubble
import io.pixdroid.feature.chat.voice.ChatTurn
import io.pixdroid.feature.chat.voice.VoiceModeState

private val PanelColor = Color(0xF5121226)
private val ErrorColor = Color(0xFFEF4444)

/** What the panel shows as a message list: the conversation so far plus what is being said or answered right now. */
internal fun panelMessages(state: VoiceModeState): List<ChatTurn> {
    val out = state.chatHistory.toMutableList()
    if (state.phase == VoicePhase.LISTENING && state.recognizedText.isNotBlank()) out += ChatTurn("user", state.recognizedText)
    return out
}

/**
 * The chat-style assistant: a panel over the current app with the whole conversation (markdown, calendar cards),
 * a text box, a tap-to-talk mic and a button that continues in the full app.
 */
@Composable
fun PixAssistantPanel(
    state: VoiceModeState,
    onClose: () -> Unit,
    onOpenChat: () -> Unit,
    onSend: (String) -> Unit,
    onMic: () -> Unit,
    onStopListening: () -> Unit,
    onInterrupt: () -> Unit,
    onCameraToggle: () -> Unit,
    onScreenCaptureToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var input by remember { mutableStateOf("") }
    val turns = panelMessages(state)
    val listState = rememberLazyListState()
    val busy = state.phase == VoicePhase.THINKING || state.phase == VoicePhase.SENDING
    val listening = state.phase == VoicePhase.LISTENING

    // Keep the newest message in view as it arrives.
    LaunchedEffect(turns.size, turns.lastOrNull()?.text?.length, busy) {
        if (turns.isNotEmpty()) listState.animateScrollToItem(turns.lastIndex + if (busy || state.errorMessage != null) 1 else 0)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(PanelColor)
            .navigationBarsPadding()
            .padding(bottom = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixMascot(size = 28.dp, mood = rememberAssistantMood(state).first, wakeUp = true)
            Text(
                headerText(state),
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary,
                modifier = Modifier.weight(1f).padding(start = 10.dp),
            )
            PanelIcon(
                if (state.isCameraActive) LucideR.drawable.lucide_ic_camera_off else LucideR.drawable.lucide_ic_camera,
                onCameraToggle,
            )
            PanelIcon(
                if (state.isScreenCaptureActive) LucideR.drawable.lucide_ic_monitor_off else LucideR.drawable.lucide_ic_monitor,
                onScreenCaptureToggle,
            )
            PanelIcon(LucideR.drawable.lucide_ic_message_square, onOpenChat)
            PanelIcon(LucideR.drawable.lucide_ic_x, onClose)
        }

        if (turns.isNotEmpty() || busy || state.errorMessage != null) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(top = 4.dp),
            ) {
                itemsIndexed(turns) { i, t ->
                    MessageBubble(
                        message = ChatMessage(
                            id = "panel-$i",
                            content = t.text,
                            sender = if (t.role == "user") MessageSender.USER else MessageSender.AGENT,
                            timestamp = 0L,
                            status = MessageStatus.RECEIVED,
                        ),
                        showMenu = false,
                    )
                }
                if (busy) {
                    item {
                        val word = io.pixdroid.feature.chat.component.rememberThinkingWord()
                        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                            Text(
                                if (io.pixdroid.feature.chat.component.isGenericThinking(state.statusText)) word else state.statusText!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary,
                            )
                            state.thoughts.takeLast(3).forEach { step ->
                                Text(
                                    "✓ $step",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                }
                state.errorMessage?.let { err ->
                    item {
                        Text(
                            err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ErrorColor,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(if (listening) R.string.panel_listening else R.string.panel_hint), color = TextTertiary) },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                    focusedBorderColor = TextSecondary, unfocusedBorderColor = TextTertiary,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (input.isNotBlank()) { onSend(input); input = "" } }),
            )
            if (input.isNotBlank()) {
                IconButton(onClick = { onSend(input); input = "" }) {
                    Icon(painterResource(LucideR.drawable.lucide_ic_send_horizontal), contentDescription = stringResource(R.string.panel_send), tint = TextPrimary)
                }
            } else {
                // Tap to talk; tap again to stop listening, or to stop a reply that is being read.
                IconButton(onClick = {
                    when {
                        busy || state.phase == VoicePhase.SPEAKING -> onInterrupt()
                        listening -> onStopListening()
                        else -> onMic()
                    }
                }) {
                    Icon(
                        painterResource(if (busy || state.phase == VoicePhase.SPEAKING) LucideR.drawable.lucide_ic_x else LucideR.drawable.lucide_ic_mic),
                        contentDescription = stringResource(R.string.panel_mic),
                        tint = if (listening) Color(0xFF34D399) else TextPrimary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun headerText(state: VoiceModeState): String = when (state.phase) {
    VoicePhase.LISTENING -> stringResource(R.string.panel_listening)
    VoicePhase.THINKING, VoicePhase.SENDING ->
        if (io.pixdroid.feature.chat.component.isGenericThinking(state.statusText)) io.pixdroid.feature.chat.component.rememberThinkingWord() else state.statusText!!
    VoicePhase.SPEAKING -> stringResource(R.string.panel_speaking)
    VoicePhase.ERROR -> stringResource(R.string.panel_error)
    else -> "Pix"
}

@Composable
private fun PanelIcon(res: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(painterResource(res), contentDescription = null, tint = TextSecondary, modifier = Modifier.size(19.dp))
    }
}
