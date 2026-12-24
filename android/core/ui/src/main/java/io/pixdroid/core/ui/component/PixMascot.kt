package io.pixdroid.core.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** What the face shows. */
enum class PixMood { Idle, Thinking, Listening, Happy, Speaking, Surprised, Confused, Sorry, Sleeping, Love }

/** PixDroid's character: a body shape with a dark visor. Geometry is on a 100x100 grid and mirrors the launcher icon. */
@Composable
fun PixMascot(
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
    mood: PixMood = PixMood.Idle,
    animated: Boolean = true,
    style: MascotStyle = MascotStyleStore.current,
    wakeUp: Boolean = false,
) {
    // One clock for every expression; each loops in LOOP_S seconds. Read only while drawing.
    val clock = if (animated) {
        rememberInfiniteTransition(label = "pix").animateFloat(
            0f, LOOP_S, infiniteRepeatable(tween((LOOP_S * 1000).toInt(), easing = LinearEasing)), label = "clock",
        )
    } else null
    val wake = remember { Animatable(if (wakeUp && animated) 0f else WAKE_S) }
    LaunchedEffect(Unit) { wake.animateTo(WAKE_S, tween((WAKE_S * 1000).toInt(), easing = LinearEasing)) }

    Canvas(modifier.size(size)) {
        if (clock == null) drawPixMascot(style, mood)
        else drawPixMascot(style, mood, clock.value, pose(mood, clock.value, wake.value), wake.value)
    }
}

/** Draws the character scaled to this scope. The defaults are the still pose, which widgets render into a bitmap. */
fun DrawScope.drawPixMascot(
    style: MascotStyle,
    mood: PixMood,
    t: Float = STILL_T,
    pose: Pose = Pose(),
    wake: Float = WAKE_S,
) {
    val unit = this.size.minDimension / 100f
    scale(unit, pivot = Offset.Zero) {
        withTransform({
            translate(pose.dx, pose.dy)
            scale(pose.scale, pose.scale, Offset(50f, 50f))
            rotate(pose.rotation, Offset(50f, 50f))
        }) {
            val pal = style.palette
            val body = style.body
            translate(top = 4f) { drawBody(body, SolidColor(pal.depth)) }
            drawBody(body, Brush.verticalGradient(listOf(pal.top, pal.bottom), startY = 9f, endY = 86f))
            if (body == MascotBody.Orbit) box(78f, 8f, 14f, 14f, pal.top, 4f)
            if (body == MascotBody.Lifted) box(66f, 12f, 22f, 22f, pal.top, 6f)
            box(22f, body.face, 56f, 24f, INK, 12f)
            drawEyes(mood, t, wake, body.face + 12f, pal.top)
            translate(top = body.head - 12f) { drawAccessory(style.accessory, body.face - body.head + 12f) }
            drawEffects(mood, t, pal.top)
        }
    }
}

private val INK = Color(0xFF0B1030)

private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, color: Color, radius: Float = 0f) =
    drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(radius, radius))

private fun DrawScope.drawBody(body: MascotBody, brush: Brush) {
    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(brush, Offset(x, y), Size(w, h), CornerRadius(r, r))
    fun circle(x: Float, y: Float, r: Float) = drawCircle(brush, r, Offset(x, y))
    fun shape(build: Path.() -> Unit) = drawPath(Path().apply(build), brush)
    when (body) {
        MascotBody.Pix -> rect(14f, 14f, 72f, 72f, 19f)
        MascotBody.Neko -> {
            val ears = Path().apply {
                moveTo(17f, 36f); lineTo(20f, 9f); lineTo(43f, 22f); close()
                moveTo(83f, 36f); lineTo(80f, 9f); lineTo(57f, 22f); close()
            }
            drawPath(ears, brush)
            drawPath(ears, brush, style = Stroke(6f, join = StrokeJoin.Round))
            rect(14f, 20f, 72f, 66f, 24f)
        }
        MascotBody.Orbit -> circle(50f, 50f, 37f)
        MascotBody.Sprout -> {
            shape {
                moveTo(50f, 26f); cubicTo(50f, 10f, 60f, 4f, 76f, 5f); cubicTo(75f, 19f, 65f, 26f, 50f, 26f); close()
            }
            rect(47f, 18f, 6f, 14f, 3f)
            rect(14f, 28f, 72f, 58f, 29f)
        }
        MascotBody.Nimbus -> {
            circle(30f, 57f, 21f); circle(70f, 57f, 21f); circle(50f, 41f, 27f)
            rect(30f, 50f, 40f, 28f, 0f)
        }
        MascotBody.Bolt -> {
            rect(47f, 6f, 6f, 14f, 3f); rect(43f, 2f, 14f, 10f, 5f)
            rect(4f, 42f, 14f, 24f, 6f); rect(82f, 42f, 14f, 24f, 6f)
            rect(12f, 17f, 76f, 69f, 12f)
        }
        MascotBody.Helmet -> shape {
            addRoundRect(
                RoundRect(
                    14f, 12f, 86f, 86f,
                    topLeftCornerRadius = CornerRadius(36f, 36f), topRightCornerRadius = CornerRadius(36f, 36f),
                    bottomRightCornerRadius = CornerRadius(8f, 8f), bottomLeftCornerRadius = CornerRadius(8f, 8f),
                )
            )
        }
        MascotBody.Visor -> rect(8f, 28f, 84f, 44f, 22f)
        MascotBody.Lifted -> shape {
            moveTo(33f, 22f); lineTo(60f, 22f); lineTo(60f, 46f); lineTo(86f, 46f); lineTo(86f, 67f)
            quadraticTo(86f, 86f, 67f, 86f); lineTo(33f, 86f); quadraticTo(14f, 86f, 14f, 67f)
            lineTo(14f, 41f); quadraticTo(14f, 22f, 33f, 22f); close()
        }
    }
}

private const val LEFT = 38.5f
private const val RIGHT = 61.5f

/** The two eyes on the visor, centred on the line [m]. */
private fun DrawScope.drawEyes(mood: PixMood, t: Float, wake: Float, m: Float, c: Color) {
    val w = t / LOOP_S * TAU
    fun eye(x: Float, width: Float, height: Float, dy: Float = 0f) =
        box(x - width / 2, m + dy - height / 2, width, height, c, min(width, height) / 3.6f)
    fun stroke(width: Float, build: Path.() -> Unit) =
        drawPath(Path().apply(build), c, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

    if (wake < WAKE_S) { // opening, then one blink
        val open = wakeOpenness(wake)
        eye(LEFT, 13f - 4f * open, 3.6f + 5.4f * open)
        eye(RIGHT, 13f - 4f * open, 3.6f + 5.4f * open)
        return
    }
    when (mood) {
        PixMood.Idle -> {
            val k = winkAmount(t)
            eye(LEFT, 9f, 9f)
            eye(RIGHT, 9f + 5f * k, 9f - 5f * k)
        }
        PixMood.Listening -> {
            val h = 13f + 2f * sin(w * 3)
            eye(LEFT, 9f, h); eye(RIGHT, 9f, h); eye(50f, 6f + 3f * abs(sin(w * 4)), 4f)
        }
        PixMood.Thinking -> listOf(38f, 50f, 62f).forEachIndexed { i, x -> eye(x, 6f, 5f, -4f * max(0f, sin(w * 3 - i * 1.1f))) }
        PixMood.Speaking -> {
            eye(LEFT, 8f, 8f); eye(RIGHT, 8f, 8f)
            listOf(46.5f, 50f, 53.5f).forEachIndexed { k, x -> eye(x, 3f, 4f + 10f * abs(sin(w * (k + 2) + k))) }
        }
        PixMood.Happy -> stroke(3.6f) {
            moveTo(32f, m + 3); lineTo(LEFT, m - 4); lineTo(45f, m + 3)
            moveTo(55f, m + 3); lineTo(RIGHT, m - 4); lineTo(68f, m + 3)
        }
        PixMood.Surprised -> {
            val r = 4f + 3f * pulse(t, 0.6f, 0.75f, 2.2f, 2.5f)
            drawCircle(c, r, Offset(LEFT, m), style = Stroke(3f))
            drawCircle(c, r, Offset(RIGHT, m), style = Stroke(3f))
        }
        PixMood.Confused -> {
            val k = pulse(t, 1.3f, 1.6f, 2.7f, 3f)
            eye(LEFT, 11f - 4f * k, 13f - 7f * k, -2f * k)
            eye(RIGHT, 7f + 4f * k, 6f + 7f * k, -2f + 2f * k)
        }
        PixMood.Sorry -> {
            val k = pulse(t, 0.2f, 0.7f, 2.4f, 2.9f)
            stroke(4.4f) {
                moveTo(32f, m + 3 * k); lineTo(45f, m - 2 * k)
                moveTo(55f, m - 2 * k); lineTo(68f, m + 3 * k)
            }
        }
        PixMood.Sleeping -> { eye(LEFT, 13f, 3.6f); eye(RIGHT, 13f, 3.6f) }
        PixMood.Love -> {
            val beat = 1f + 0.25f * max(0f, sin(w * 4)).let { it * it * it }
            heart(LEFT, m, beat, c); heart(RIGHT, m, beat, c)
        }
    }
}

private fun DrawScope.heart(x: Float, y: Float, k: Float, color: Color, alpha: Float = 1f) {
    val p = Path().apply {
        moveTo(x, y + 6 * k); lineTo(x - 6.5f * k, y)
        cubicTo(x - 8.5f * k, y - 4 * k, x - 2.5f * k, y - 7 * k, x, y - 3 * k)
        cubicTo(x + 2.5f * k, y - 7 * k, x + 8.5f * k, y - 4 * k, x + 6.5f * k, y)
        close()
    }
    drawPath(p, color, alpha = alpha.coerceIn(0f, 1f))
}

/** Things floating around the body: rings, "!", "?", a tear, hearts, sleeping z's. */
private fun DrawScope.drawEffects(mood: PixMood, t: Float, c: Color) {
    val w = t / LOOP_S * TAU
    fun mark(width: Float, color: Color, alpha: Float, build: Path.() -> Unit) = drawPath(
        Path().apply(build), color, alpha = alpha.coerceIn(0f, 1f),
        style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    when (mood) {
        PixMood.Listening -> repeat(2) { k ->
            val p = (t + k * 0.5f) % 1f
            drawCircle(c, 40f + p * 18f, Offset(50f, 52f), alpha = 0.55f * (1 - p), style = Stroke(2f))
        }
        PixMood.Surprised -> {
            val a = pulse(t, 0.6f, 0.75f, 2.2f, 2.5f)
            mark(6f, c, a) { moveTo(94f, 9f); lineTo(94f, 21f); moveTo(94f, 31f); lineTo(94f, 31.5f) }
        }
        PixMood.Confused -> {
            val y = -3f * sin(w * 2)
            mark(4.5f, c, 1f) {
                moveTo(88f, 6f + y); cubicTo(90f, y - 3, 101f, y - 1, 99f, 7f + y)
                quadraticTo(98f, 11f + y, 94f, 13f + y); lineTo(94f, 16f + y)
                moveTo(94f, 23f + y); lineTo(94f, 23.5f + y)
            }
        }
        PixMood.Sorry -> drawCircle(
            Color(0xFF7DC8FF), 3.2f, Offset(31f, 66f + ease(1.2f, 2.4f, t) * 18f),
            alpha = pulse(t, 1.1f, 1.3f, 2.2f, 2.5f).coerceIn(0f, 1f),
        )
        PixMood.Love -> listOf(88f, 10f, 80f).forEachIndexed { k, x ->
            val p = (t / LOOP_S * 2 + k / 3f) % 1f
            heart(x, 60f - p * 55f, 0.7f + p * 0.5f, Color(0xFFFF6B9A), 1f - p)
        }
        PixMood.Sleeping -> repeat(2) { k ->
            val p = (t * 0.8f + k * 0.5f) % 1f
            val x = 80f + p * 14f
            val y = 24f - p * 26f
            val z = 7f + p * 6f
            mark(2.5f, Color(0xFF9AA6D6), 1f - p) { moveTo(x, y); lineTo(x + z, y); lineTo(x, y + z); lineTo(x + z, y + z) }
        }
        else -> {}
    }
}

/** Drawn for a head whose top is at y=12; [face] is the visor's top in that same space. */
private fun DrawScope.drawAccessory(accessory: MascotAccessory, face: Float) {
    when (accessory) {
        MascotAccessory.None -> {}
        MascotAccessory.Cap -> {
            box(20f, 2f, 60f, 12f, Color(0xFFE11D48), 6f)
            box(52f, 11f, 34f, 4f, Color(0xFF9F1239), 2f)
        }
        MascotAccessory.Glasses -> {
            val frame = Stroke(width = 2.5f)
            drawRoundRect(Color.White, Offset(28f, face + 3f), Size(21f, 18f), CornerRadius(6f, 6f), style = frame)
            drawRoundRect(Color.White, Offset(51f, face + 3f), Size(21f, 18f), CornerRadius(6f, 6f), style = frame)
        }
        MascotAccessory.Antenna -> {
            box(48f, 4f, 4f, 9f, INK, 1.5f)
            box(44f, 0f, 12f, 6f, Color(0xFFFF4D6D), 3f)
        }
        MascotAccessory.Headphones -> {
            box(12f, 9f, 76f, 4f, INK, 2f)
            box(7f, 34f, 9f, 26f, INK, 4f)
            box(84f, 34f, 9f, 26f, INK, 4f)
        }
        MascotAccessory.Crown -> {
            val gold = Color(0xFFFFC21F)
            box(26f, 4f, 48f, 9f, gold, 2f)
            box(26f, 0f, 9f, 6f, gold, 1.5f)
            box(45.5f, 0f, 9f, 6f, gold, 1.5f)
            box(65f, 0f, 9f, 6f, gold, 1.5f)
        }
        MascotAccessory.Bow -> {
            box(58f, 4f, 12f, 11f, Color(0xFFFF4FA3), 3f)
            box(72f, 4f, 12f, 11f, Color(0xFFFF4FA3), 3f)
            box(68f, 7f, 5f, 5f, Color(0xFFC2347A), 1.5f)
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
