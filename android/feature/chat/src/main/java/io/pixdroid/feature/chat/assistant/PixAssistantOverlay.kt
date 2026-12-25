package io.pixdroid.feature.chat.assistant

import androidx.camera.view.PreviewView
import androidx.camera.view.PreviewView.ImplementationMode
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.R as LucideR
import io.pixdroid.core.domain.model.VoicePhase
import io.pixdroid.core.ui.component.MascotStyleStore
import io.pixdroid.core.ui.component.PixMascot
import io.pixdroid.core.ui.component.pixPanel
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.voice.CameraCaptureManager
import io.pixdroid.feature.chat.voice.VoiceModeState
import io.pixdroid.feature.chat.voice.isInterruptable
import kotlinx.coroutines.delay

private val ErrorColor = Color(0xFFEF4444)

/** What the text card shows right now: the error, else the reply, else what you are saying. Empty means no card. */
internal fun overlayText(state: VoiceModeState): String {
    state.errorMessage?.takeIf { it.isNotBlank() }?.let { return it }
    if (state.responseText.isNotBlank() &&
        (state.phase == VoicePhase.SPEAKING || state.phase == VoicePhase.THINKING || state.phase == VoicePhase.ERROR || state.phase == VoicePhase.IDLE)
    ) return state.responseText
    if (state.phase == VoicePhase.LISTENING && state.recognizedText.isNotBlank()) return state.recognizedText
    if (state.phase == VoicePhase.THINKING && state.recognizedText.isNotBlank()) return state.recognizedText
    return ""
}

internal fun moodFor(phase: VoicePhase): PixMood = when (phase) {
    VoicePhase.LISTENING -> PixMood.Listening
    VoicePhase.THINKING, VoicePhase.SENDING -> PixMood.Thinking
    VoicePhase.SPEAKING -> PixMood.Speaking
    VoicePhase.ERROR -> PixMood.Sorry
    VoicePhase.PAUSED -> PixMood.Sleeping
    VoicePhase.IDLE -> PixMood.Idle
}

private val THANKS = listOf("thank", "תודה", "ありがとう")

/** A short expression after a reply: it asked something back, you said thanks, or it is simply done. */
internal fun reactionFor(heard: String, reply: String): PixMood = when {
    THANKS.any { heard.contains(it, ignoreCase = true) } -> PixMood.Love
    reply.trimEnd().endsWith('?') || reply.trimEnd().endsWith('？') -> PixMood.Confused
    else -> PixMood.Happy
}

/** The face for this state, plus a callback for when you cut the assistant off (it looks surprised). */
@Composable
internal fun rememberAssistantMood(state: VoiceModeState): Pair<PixMood, () -> Unit> {
    var heard by remember { mutableStateOf("") }
    var speaking by remember { mutableStateOf(false) }
    var reaction by remember { mutableStateOf<PixMood?>(null) }
    if (state.recognizedText.isNotBlank()) androidx.compose.runtime.SideEffect { heard = state.recognizedText }
    LaunchedEffect(state.phase) {
        if (state.phase == VoicePhase.SPEAKING) speaking = true
        else if (speaking) {
            speaking = false
            if (reaction == null && state.phase != VoicePhase.ERROR) reaction = reactionFor(heard, state.responseText)
        }
    }
    LaunchedEffect(reaction) {
        if (reaction != null) { delay(2500); reaction = null }
    }
    val talking = state.phase == VoicePhase.LISTENING && state.recognizedText.isNotBlank()
    val resting = state.phase == VoicePhase.IDLE || state.phase == VoicePhase.LISTENING
    val mood = reaction?.takeIf { resting && !talking } ?: moodFor(state.phase)
    return mood to { reaction = PixMood.Surprised }
}

private fun glowStrength(phase: VoicePhase): Float = when (phase) {
    VoicePhase.LISTENING -> 0.6f
    VoicePhase.SPEAKING -> 0.95f
    VoicePhase.THINKING, VoicePhase.SENDING -> 0.75f
    VoicePhase.ERROR -> 0.25f
    else -> 0.35f
}

/**
 * The assistant overlay: just the glowing pixel character. When there is something to say, a card grows
 * next to it and wraps the text. Tap the character to stop it talking or to open the small control row
 * (mic, camera, screen, move, close).
 */
@Composable
fun PixAssistantOverlay(
    state: VoiceModeState,
    isAtTop: Boolean,
    onClose: () -> Unit,
    onOpenChat: () -> Unit,
    onInterrupt: () -> Unit,
    onListeningPauseToggle: () -> Unit,
    onPositionChange: (Boolean) -> Unit,
    onCameraToggle: () -> Unit,
    onScreenCaptureToggle: () -> Unit,
    cameraCaptureManager: CameraCaptureManager,
    modifier: Modifier = Modifier,
) {
    var controls by remember { mutableStateOf(false) }
    // Keep the card for a moment after the text goes empty, so it does not flicker between phases.
    val live = overlayText(state)
    var text by remember { mutableStateOf(live) }
    val (mood, surprise) = rememberAssistantMood(state)
    LaunchedEffect(live) {
        if (live.isNotEmpty()) text = live else { delay(1500); text = "" }
    }
    val palette = MascotStyleStore.current.palette
    val strength = glowStrength(state.phase)
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.75f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "pulse",
    )

    val card: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = text.isNotEmpty(),
            enter = fadeIn(), exit = fadeOut(),
        ) {
            Column(
                Modifier
                    .padding(vertical = 8.dp)
                    .widthIn(max = 330.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .pixPanel(RoundedCornerShape(22.dp))
                    // Tap the answer to continue in the full chat.
                    .clickable(onClick = onOpenChat)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.errorMessage != null) ErrorColor else TextPrimary,
                    )
                }
                Text(
                    androidx.compose.ui.res.stringResource(io.pixdroid.feature.chat.R.string.panel_tap_open),
                    style = MaterialTheme.typography.labelSmall, color = TextSecondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }

    val controlRow: @Composable () -> Unit = {
        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.padding(vertical = 4.dp).clip(RoundedCornerShape(50)).pixPanel(RoundedCornerShape(50)).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val micOn = state.phase == VoicePhase.LISTENING || state.phase == VoicePhase.PAUSED
                CtrlIcon(
                    if (state.phase == VoicePhase.PAUSED) LucideR.drawable.lucide_ic_mic_off else LucideR.drawable.lucide_ic_mic,
                    enabled = micOn, tint = TextPrimary, onClick = onListeningPauseToggle,
                )
                CtrlIcon(
                    if (state.isCameraActive) LucideR.drawable.lucide_ic_camera_off else LucideR.drawable.lucide_ic_camera,
                    tint = if (state.isCameraActive) palette.top else TextSecondary, onClick = onCameraToggle,
                )
                CtrlIcon(
                    if (state.isScreenCaptureActive) LucideR.drawable.lucide_ic_monitor_off else LucideR.drawable.lucide_ic_monitor,
                    tint = if (state.isScreenCaptureActive) palette.top else TextSecondary, onClick = onScreenCaptureToggle,
                )
                CtrlIcon(
                    if (isAtTop) LucideR.drawable.lucide_ic_chevron_down else LucideR.drawable.lucide_ic_chevron_up,
                    tint = TextSecondary, onClick = { onPositionChange(!isAtTop) },
                )
                CtrlIcon(LucideR.drawable.lucide_ic_message_square, tint = TextSecondary, onClick = onOpenChat)
                CtrlIcon(LucideR.drawable.lucide_ic_x, tint = TextSecondary, onClick = onClose)
            }
        }
    }

    val character: @Composable () -> Unit = {
        Box(
            Modifier
                .size(104.dp)
                .drawBehind {
                    val p = pulse.value
                    drawCircle(
                        Brush.radialGradient(
                            listOf(palette.glow.copy(alpha = 0.55f * strength * p), palette.glow.copy(alpha = 0.18f * strength), Color.Transparent),
                            radius = size.minDimension * 0.95f
                        ),
                        radius = size.minDimension * 0.95f,
                    )
                }
                .pointerInput(state.phase) {
                    detectTapGestures(
                        onTap = { if (state.phase.isInterruptable) { surprise(); onInterrupt() } else controls = !controls },
                        onLongPress = { onClose() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            PixMascot(size = 80.dp, mood = mood, wakeUp = true)
        }
    }

    // The character never moves: the card and controls grow away from it, toward the middle of the screen.
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isAtTop) { character(); controlRow(); card() } else { card(); controlRow(); character() }
        AnimatedVisibility(visible = state.isCameraActive) { CameraPreview(cameraCaptureManager) }
    }
}

/** The camera's live picture; frames sent to the model are taken from it, so every assistant style needs one. */
@Composable
internal fun CameraPreview(cameraCaptureManager: CameraCaptureManager) {
    val lifecycleOwner = LocalLifecycleOwner.current
    Box(Modifier.padding(top = 6.dp).width(120.dp).height(90.dp).clip(RoundedCornerShape(12.dp))) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = ImplementationMode.COMPATIBLE
                    cameraCaptureManager.bind(lifecycleOwner, this)
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
    DisposableEffect(Unit) { onDispose { cameraCaptureManager.unbind() } }
}

@Composable
private fun CtrlIcon(res: Int, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        Icon(painterResource(res), contentDescription = null, modifier = Modifier.size(20.dp).alpha(if (enabled) 1f else 0.4f), tint = tint)
    }
}
