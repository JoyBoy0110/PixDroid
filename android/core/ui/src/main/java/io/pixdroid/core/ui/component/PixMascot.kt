package io.pixdroid.core.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Mood changes the mouth and how fast the block bobs. */
enum class PixMood { Idle, Thinking, Listening, Happy }

/**
 * PixDroid's mascot: a cyan pixel block with a cute face.
 * The geometry is defined on a 100x100 grid and mirrors the launcher icon.
 */
@Composable
fun PixMascot(
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    mood: PixMood = PixMood.Idle,
    animated: Boolean = true,
    style: MascotStyle = MascotStyleStore.current,
) {
    val transition = rememberInfiniteTransition(label = "pix")
    val bob by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (mood == PixMood.Thinking) 500 else 1600, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "bob",
    )
    // Eyes are open (1f) except for a quick blink every ~4s.
    val eyeOpen by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 4200
                1f at 0
                1f at 3900
                0.1f at 4000
                1f at 4100
            }
        ),
        label = "blink",
    )
    val shift = if (animated) bob else 0f
    val eyes = if (animated) eyeOpen else 1f

    Canvas(
        modifier = modifier
            .size(size)
            .graphicsLayer { translationY = -shift * 4.dp.toPx() }
    ) {
        drawPixMascot(style, mood, eyes)
    }
}

/** Draws the character on the 100x100 grid scaled to this scope. Also used to render it into a bitmap for widgets. */
fun DrawScope.drawPixMascot(style: MascotStyle, mood: PixMood, eyes: Float = 1f) {
    val pal = style.palette
    val s = this.size.minDimension / 100f
    fun r(x: Float, y: Float, w: Float, h: Float, color: Color, radius: Float = 0f, brush: Brush? = null) {
        val tl = Offset(x * s, y * s)
        val sz = Size(w * s, h * s)
        val cr = CornerRadius(radius * s, radius * s)
        if (brush != null) drawRoundRect(brush, tl, sz, cr) else drawRoundRect(color, tl, sz, cr)
    }

    // Depth (the block's underside)
    r(14f, 18f, 72f, 72f, pal.depth, 14f)
    // Front face
    r(
        14f, 12f, 72f, 72f, Color.Unspecified, 14f,
        Brush.verticalGradient(listOf(pal.top, pal.bottom), startY = 12f * s, endY = 84f * s)
    )
    // Pixel highlights
    r(22f, 19f, 7f, 7f, Color.White.copy(alpha = 0.65f), 1.5f)
    r(31f, 19f, 4f, 4f, Color.White.copy(alpha = 0.4f), 1f)
    // Eyes
    val eyeH = 14f * eyes
    val eyeY = 40f + (14f - eyeH) / 2f
    r(31f, eyeY, 10f, eyeH, Color(0xFF0B1030), 3f)
    r(59f, eyeY, 10f, eyeH, Color(0xFF0B1030), 3f)
    if (eyes > 0.5f) {
        r(33f, 42f, 4f, 4f, Color.White, 1f)
        r(61f, 42f, 4f, 4f, Color.White, 1f)
    }
    // Cheeks
    r(21f, 58f, 9f, 6f, Color(0xFFFF8FB8).copy(alpha = 0.85f), 2f)
    r(70f, 58f, 9f, 6f, Color(0xFFFF8FB8).copy(alpha = 0.85f), 2f)
    // Accessory
    val ink = Color(0xFF0B1030)
    when (style.accessory) {
        MascotAccessory.None -> {}
        MascotAccessory.Cap -> {
            r(20f, 2f, 60f, 12f, Color(0xFFE11D48), 6f)
            r(52f, 11f, 34f, 4f, Color(0xFF9F1239), 2f)
        }
        MascotAccessory.Glasses -> {
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f * s)
            drawRoundRect(ink, Offset(26f * s, 35f * s), Size(20f * s, 22f * s), CornerRadius(6f * s), style = st)
            drawRoundRect(ink, Offset(54f * s, 35f * s), Size(20f * s, 22f * s), CornerRadius(6f * s), style = st)
            r(46f, 42f, 8f, 2.5f, ink, 1f)
        }
        MascotAccessory.Antenna -> {
            r(48f, 4f, 4f, 9f, ink, 1.5f)
            r(44f, 0f, 12f, 6f, Color(0xFFFF4D6D), 3f)
        }
        MascotAccessory.Headphones -> {
            r(12f, 9f, 76f, 4f, ink, 2f)
            r(7f, 34f, 9f, 26f, ink, 4f)
            r(84f, 34f, 9f, 26f, ink, 4f)
        }
        MascotAccessory.Crown -> {
            r(26f, 4f, 48f, 9f, Color(0xFFFFC21F), 2f)
            r(26f, 0f, 9f, 6f, Color(0xFFFFC21F), 1.5f)
            r(45.5f, 0f, 9f, 6f, Color(0xFFFFC21F), 1.5f)
            r(65f, 0f, 9f, 6f, Color(0xFFFFC21F), 1.5f)
        }
        MascotAccessory.Bow -> {
            r(58f, 4f, 12f, 11f, Color(0xFFFF4FA3), 3f)
            r(72f, 4f, 12f, 11f, Color(0xFFFF4FA3), 3f)
            r(68f, 7f, 5f, 5f, Color(0xFFC2347A), 1.5f)
        }
    }
    // Mouth (pixel smile); open when happy/listening, flat when thinking
    when (mood) {
        PixMood.Thinking -> r(44f, 64f, 12f, 4f, Color(0xFF0B1030), 2f)
        PixMood.Listening, PixMood.Happy -> {
            r(42f, 60f, 16f, 10f, Color(0xFF0B1030), 4f)
            r(46f, 65f, 8f, 4f, Color(0xFFFF6B9A), 2f)
        }
        PixMood.Idle -> {
            r(40f, 60f, 5f, 4f, Color(0xFF0B1030), 1.5f)
            r(44f, 64f, 12f, 4f, Color(0xFF0B1030), 1.5f)
            r(55f, 60f, 5f, 4f, Color(0xFF0B1030), 1.5f)
        }
    }
}

/** The character as a bitmap (still pose), for places Compose cannot reach such as home screen widgets. */
fun renderMascotBitmap(style: MascotStyle, mood: PixMood, px: Int): android.graphics.Bitmap {
    val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = androidx.compose.ui.graphics.Canvas(bmp.asImageBitmap())
    androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
        androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, canvas, Size(px.toFloat(), px.toFloat())
    ) { drawPixMascot(style, mood) }
    return bmp
}
