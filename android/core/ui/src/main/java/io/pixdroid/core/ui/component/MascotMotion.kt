package io.pixdroid.core.ui.component

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Timing of the character's animations, in seconds. No Compose here, so it is plain unit-testable. */
internal const val LOOP_S = 3f
internal const val WAKE_S = 1.2f

/** A moment inside the wink, so a still picture looks like the logo. */
internal const val STILL_T = 1.4f
internal const val TAU = (2 * PI).toFloat()

/** How the whole body moves, on the 100x100 grid. */
data class Pose(val dx: Float = 0f, val dy: Float = 0f, val rotation: Float = 0f, val scale: Float = 1f)

/** 0 before [a], 1 after [b], smooth in between. */
internal fun ease(a: Float, b: Float, t: Float): Float {
    val x = ((t - a) / (b - a)).coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

/** Rises over a..b, holds, falls over c..d. */
internal fun pulse(t: Float, a: Float, b: Float, c: Float, d: Float) = ease(a, b, t) - ease(c, d, t)

/** Idle: both eyes open (0), winks once per loop (1), opens again. */
internal fun winkAmount(t: Float) = pulse(t, 1f, 1.15f, 1.75f, 1.9f)

/** Wake-up: eyes open, then blink once. */
internal fun wakeOpenness(w: Float) = (ease(0.15f, 0.4f, w) - pulse(w, 0.55f, 0.62f, 0.68f, 0.75f)).coerceIn(0f, 1f)

internal fun pose(mood: PixMood, t: Float, wake: Float): Pose {
    val w = t / LOOP_S * TAU
    if (wake < WAKE_S) return Pose(dy = -9f * sin(PI.toFloat() * ((wake - 0.75f) / 0.4f).coerceIn(0f, 1f)))
    return when (mood) {
        PixMood.Idle -> Pose(dy = sin(w) * 3f)
        PixMood.Listening -> Pose()
        PixMood.Thinking -> Pose(rotation = 4f * sin(w))
        PixMood.Speaking -> Pose(dy = -1.5f * abs(sin(w * 3)))
        PixMood.Happy -> {
            val p = t % 1f
            Pose(dy = -11f * sin(PI.toFloat() * min(1f, p / 0.6f)), scale = 1f - 0.05f * pulse(p, 0.6f, 0.7f, 0.75f, 0.9f))
        }
        PixMood.Surprised -> Pose(dy = -9f * pulse(t, 0.6f, 0.75f, 0.8f, 1.1f), scale = 1f + 0.08f * pulse(t, 0.6f, 0.75f, 2.2f, 2.5f))
        PixMood.Confused -> Pose(rotation = -9f + 18f * pulse(t, 1.3f, 1.6f, 2.7f, 3f))
        PixMood.Sorry -> {
            val k = pulse(t, 0.2f, 0.7f, 2.4f, 2.9f)
            Pose(dx = 2.5f * sin(w * 5) * pulse(t, 0.8f, 1f, 1.8f, 2f), dy = 6f * k, scale = 1f - 0.05f * k)
        }
        PixMood.Sleeping -> Pose(scale = 1f - 0.025f * (1 + sin(w)))
        PixMood.Love -> Pose(scale = 1f + 0.03f * max(0f, sin(w * 4)).let { it * it * it })
    }
}
