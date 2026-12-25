package io.pixdroid.core.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Colours of the glow, in drawing order. Vivid on purpose: cyan, violet, pink, amber. */
private val GLOW = listOf(Color(0xFF00D4FF), Color(0xFFA855F7), Color(0xFFEC4899), Color(0xFFFBBF24))

/** Where blob [i] sits (0..1 of the width) and how high it rides, for animation phase [t] (0..1). Pure, so it is testable. */
internal fun blobPosition(i: Int, t: Float, intensity: Float): Pair<Float, Float> {
    val a = (t + i * 0.25f) * 2f * PI.toFloat()
    // Whole-number frequencies only: at t = 1 every term is back where it was at t = 0, so the
    // looping animation has no visible jump where it restarts.
    val x = 0.5f + 0.38f * sin(a * (1 + i % 2) + i)
    val y = 0.5f + (0.25f + 0.2f * intensity) * cos(a * 2f + i * 1.7f)
    return x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
}

/**
 * Siri/Gemini-style living glow: soft colour blobs that drift and swell with [intensity]
 * (0 = idle, 1 = speaking loudly). Draws only, so it is cheap and works inside overlay windows.
 */
@Composable
fun SiriGlow(intensity: Float, modifier: Modifier = Modifier) {
    val level by animateFloatAsState(intensity.coerceIn(0f, 1f), tween(500, easing = FastOutSlowInEasing), label = "glow")
    val transition = rememberInfiniteTransition(label = "glow-loop")
    val t by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart), label = "t")
    val pulse by transition.animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "pulse")
    Canvas(modifier.fillMaxSize()) {
        val base = size.minDimension
        GLOW.forEachIndexed { i, c ->
            val (px, py) = blobPosition(i, t, level)
            val centre = Offset(size.width * px, size.height * (0.35f + 0.65f * py))
            val radius = base * (0.55f + 0.45f * level) * pulse
            drawCircle(
                Brush.radialGradient(
                    listOf(c.copy(alpha = 0.18f + 0.50f * level), Color.Transparent),
                    center = centre, radius = radius,
                ),
                radius = radius, center = centre,
            )
        }
    }
}

/** Slow, subtle version for screen backgrounds. */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    // It drifts too slowly to need the screen's full frame rate, which would keep the display awake for nothing.
    val t by produceState(0f) {
        while (true) {
            delay(100)
            value = (value + 100f / 26000f) % 1f
        }
    }
    Canvas(modifier.fillMaxSize()) {
        GLOW.forEachIndexed { i, c ->
            val a = (t + i * 0.25f) * 2f * PI.toFloat() // whole-number frequencies below keep the loop seamless
            // Blob centres stay well inside the screen and the tint is gentle, so no edge looks washed out.
            val centre = Offset(size.width * (0.5f + 0.28f * sin(a + i)), size.height * (0.5f + 0.35f * cos(a + i * 2f)))
            val radius = size.width * 0.7f
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = 0.06f), Color.Transparent), center = centre, radius = radius),
                radius = radius, center = centre,
            )
        }
    }
}
