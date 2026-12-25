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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import io.pixdroid.core.ui.component.pixPanel
import io.pixdroid.core.ui.theme.LocalPixPalette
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

private val ErrorColor = Color(0xFFEF4444)

/** What the panel shows as a message list: the conversation so far plus what is being said or answered right now. */
internal fun panelMessages(state: VoiceModeState): List<ChatTurn> {
    val out = state.chatHistory.toMutableList()
    if (state.phase == VoicePhase.LISTENING && state.recognizedText.isNotBlank()) out += ChatTurn("user", state.recognizedText)
    if (state.partialText.isNotBlank()) out += ChatTurn("assistant", state.partialText)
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
    cameraCaptureManager: io.pixdroid.feature.chat.voice.CameraCaptureManager,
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

    val palette = LocalPixPalette.current
    val panel = RoundedCornerShape(28.dp)
    // Pix sits on the top edge of the card; the Box keeps it inside the touchable bounds.
    Box(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
    Column(
        modifier = Modifier
            .padding(top = 34.dp)
            .fillMaxWidth()
            .clip(panel)
            .pixPanel(panel)
            .navigationBarsPadding()
            .padding(bottom = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 98.dp, end = 4.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                headerText(state),
                style = MaterialTheme.typography.labelLarge,
                color = phaseColor(state.phase),
                modifier = Modifier.weight(1f),
            )
            PanelIcon(LucideR.drawable.lucide_ic_maximize_2, stringResource(R.string.panel_open_chat), onOpenChat)
            PanelIcon(LucideR.drawable.lucide_ic_x, stringResource(R.string.panel_close), onClose)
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
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp)).background(ErrorColor.copy(alpha = 0.14f)).padding(12.dp),
                        )
                    }
                }
            }
        }

        if (state.isCameraActive) Box(Modifier.padding(start = 14.dp)) { CameraPreview(cameraCaptureManager) }

        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelToggle(LucideR.drawable.lucide_ic_camera, stringResource(R.string.panel_camera), state.isCameraActive, onCameraToggle)
            PanelToggle(LucideR.drawable.lucide_ic_monitor, stringResource(R.string.panel_screen), state.isScreenCaptureActive, onScreenCaptureToggle)
        }

        // One capsule, one main key: talk, stop or send.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(28.dp)).background(palette.fill).padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(if (listening) R.string.panel_listening else R.string.panel_hint), color = TextSecondary) },
                maxLines = 4,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                    focusedBorderColor = Color.Transparent, unfocusedBorderColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (input.isNotBlank()) { onSend(input); input = "" } }),
            )
            val stop = busy || state.phase == VoicePhase.SPEAKING
            val send = input.isNotBlank()
            FilledIconButton(
                // Tap to talk; tap again to stop listening, or to stop a reply that is being read.
                onClick = {
                    when {
                        send -> { onSend(input); input = "" }
                        stop -> onInterrupt()
                        listening -> onStopListening()
                        else -> onMic()
                    }
                },
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(13.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (listening && !send) ListeningColor else palette.accent,
                    contentColor = if (listening && !send) Color(0xFF0B1030) else palette.onAccent,
                ),
            ) {
                Icon(
                    painterResource(
                        when {
                            send -> LucideR.drawable.lucide_ic_send_horizontal
                            stop -> LucideR.drawable.lucide_ic_square
                            else -> LucideR.drawable.lucide_ic_mic
                        }
                    ),
                    contentDescription = stringResource(if (send) R.string.panel_send else R.string.panel_mic),
                )
            }
        }
    }
    PixMascot(size = 72.dp, mood = rememberAssistantMood(state).first, modifier = Modifier.padding(start = 16.dp), wakeUp = true)
    }
}

private val ListeningColor = Color(0xFF34D399)

@Composable
private fun phaseColor(phase: VoicePhase): Color = when (phase) {
    VoicePhase.SPEAKING -> if (LocalPixPalette.current.dark) Color(0xFF2FD17F) else Color(0xFF0E7A45)
    VoicePhase.ERROR -> ErrorColor
    VoicePhase.LISTENING -> LocalPixPalette.current.accent
    else -> TextSecondary
}

@Composable
private fun PanelToggle(res: Int, label: String, on: Boolean, onClick: () -> Unit) {
    val palette = LocalPixPalette.current
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(if (on) palette.accent else palette.fill)
            .toggleable(value = on, onValueChange = { onClick() }).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val tint = if (on) palette.onAccent else TextPrimary
        Icon(painterResource(res), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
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
private fun PanelIcon(res: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(res), contentDescription = label, tint = TextSecondary, modifier = Modifier.size(19.dp))
    }
}
