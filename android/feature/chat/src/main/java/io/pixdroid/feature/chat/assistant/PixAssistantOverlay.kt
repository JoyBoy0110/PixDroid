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
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.feature.chat.voice.CameraCaptureManager
import io.pixdroid.feature.chat.voice.VoiceModeState
import io.pixdroid.feature.chat.voice.isInterruptable

private val CardColor = Color(0xF2141428)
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
    VoicePhase.SPEAKING -> PixMood.Happy
    else -> PixMood.Idle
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
    onInterrupt: () -> Unit,
    onListeningPauseToggle: () -> Unit,
    onPositionChange: (Boolean) -> Unit,
    onCameraToggle: () -> Unit,
    onScreenCaptureToggle: () -> Unit,
    cameraCaptureManager: CameraCaptureManager,
    modifier: Modifier = Modifier,
) {
    var controls by remember { mutableStateOf(false) }
    val text = overlayText(state)
    val glow = MascotStyleStore.current.palette.glow
    val strength = glowStrength(state.phase)
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.75f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "pulse",
    )

    val card: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = text.isNotEmpty(),
            enter = fadeIn() + expandVertically(expandFrom = if (isAtTop) Alignment.Top else Alignment.Bottom),
            exit = fadeOut() + shrinkVertically(shrinkTowards = if (isAtTop) Alignment.Top else Alignment.Bottom),
        ) {
            Column(
                Modifier
                    .padding(bottom = if (isAtTop) 0.dp else 10.dp, top = if (isAtTop) 10.dp else 0.dp)
                    .widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(CardColor)
                    .animateContentSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.errorMessage != null) ErrorColor else TextPrimary,
                    )
                }
                if (state.phase == VoicePhase.LISTENING || state.phase == VoicePhase.THINKING) {
                    state.statusText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
        }
    }

    val character: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier
                    .size(96.dp)
                    .drawBehind {
                        drawCircle(
                            Brush.radialGradient(
                                listOf(glow.copy(alpha = 0.55f * strength * pulse), glow.copy(alpha = 0.18f * strength), Color.Transparent),
                                radius = size.minDimension * 0.95f
                            ),
                            radius = size.minDimension * 0.95f,
                        )
                    }
                    .pointerInput(state.phase) {
                        detectTapGestures(
                            onTap = { if (state.phase.isInterruptable) onInterrupt() else controls = !controls },
                            onLongPress = { onClose() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                PixMascot(size = 60.dp, mood = moodFor(state.phase))
            }
            AnimatedVisibility(visible = controls) {
                Row(
                    Modifier.clip(RoundedCornerShape(50)).background(CardColor).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val micOn = state.phase == VoicePhase.LISTENING || state.phase == VoicePhase.PAUSED
                    CtrlIcon(
                        if (state.phase == VoicePhase.PAUSED) LucideR.drawable.lucide_ic_mic_off else LucideR.drawable.lucide_ic_mic,
                        enabled = micOn, tint = TextPrimary, onClick = onListeningPauseToggle,
                    )
                    CtrlIcon(
                        if (state.isCameraActive) LucideR.drawable.lucide_ic_camera_off else LucideR.drawable.lucide_ic_camera,
                        tint = if (state.isCameraActive) MascotStyleStore.current.palette.top else TextSecondary, onClick = onCameraToggle,
                    )
                    CtrlIcon(
                        if (state.isScreenCaptureActive) LucideR.drawable.lucide_ic_monitor_off else LucideR.drawable.lucide_ic_monitor,
                        tint = if (state.isScreenCaptureActive) MascotStyleStore.current.palette.top else TextSecondary, onClick = onScreenCaptureToggle,
                    )
                    CtrlIcon(
                        if (isAtTop) LucideR.drawable.lucide_ic_chevron_down else LucideR.drawable.lucide_ic_chevron_up,
                        tint = TextSecondary, onClick = { onPositionChange(!isAtTop) },
                    )
                    CtrlIcon(LucideR.drawable.lucide_ic_x, tint = TextSecondary, onClick = onClose)
                }
            }
        }
    }

    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isAtTop) { character(); card() } else { card(); character() }
        AnimatedVisibility(visible = state.isCameraActive) {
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
    }
}

@Composable
private fun CtrlIcon(res: Int, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(painterResource(res), contentDescription = null, modifier = Modifier.size(19.dp).alpha(if (enabled) 1f else 0.4f), tint = tint)
    }
}
