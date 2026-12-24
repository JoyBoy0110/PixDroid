package io.pixdroid.core.ui.component

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.max

/*
 * The accessories, fitted to each body on the same 100x100 grid as the character.
 * [cx], [top], [width]: where a small hat rests. [left], [right], [ear]: where headphone cups sit.
 */
private class Fit(val cx: Float, val top: Float, val width: Float, val left: Float, val right: Float, val ear: Float)

private val MascotBody.fit: Fit
    get() = when (this) {
        MascotBody.Pix -> Fit(50f, 14f, 52f, 14f, 86f, 50f)
        MascotBody.Neko -> Fit(50f, 21f, 44f, 14f, 86f, 53f)
        MascotBody.Orbit -> Fit(50f, 13f, 42f, 13f, 87f, 50f)
        MascotBody.Sprout -> Fit(50f, 30f, 46f, 14f, 86f, 57f)
        MascotBody.Nimbus -> Fit(50f, 15f, 40f, 10f, 90f, 57f)
        MascotBody.Bolt -> Fit(50f, 20f, 62f, 9f, 91f, 54f)
        MascotBody.Helmet -> Fit(50f, 13f, 44f, 14f, 86f, 54f)
        MascotBody.Visor -> Fit(50f, 28f, 54f, 8f, 92f, 50f)
        MascotBody.Lifted -> Fit(37f, 23f, 44f, 14f, 86f, 64f)
    }

private val PINK = Color(0xFFFF4D6D)
private val PINK_LIGHT = Color(0xFFFFD0D8)
private val SLATE = Color(0xFF3D4A80)
private val GOLD_DARK = Color(0xFFC28300)
private val GOLD_TIP = Color(0xFFFFD94A)
private val GEM = Color(0xFFE11D48)
private val CAP_DARK = Color(0xFFA50F33)

private fun vertical(from: Float, to: Float, top: Long, bottom: Long) =
    Brush.verticalGradient(listOf(Color(top), Color(bottom)), startY = from, endY = to)

private fun path(build: Path.() -> Unit) = Path().apply(build)

private fun DrawScope.fill(brush: Brush, build: Path.() -> Unit) = drawPath(path(build), brush)
private fun DrawScope.fill(color: Color, build: Path.() -> Unit) = drawPath(path(build), color)

private fun DrawScope.line(color: Color, width: Float, build: Path.() -> Unit) =
    drawPath(path(build), color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

/** An oval centred on (x, y), turned by [degrees]. */
private fun DrawScope.oval(x: Float, y: Float, rx: Float, ry: Float, brush: Brush, degrees: Float = 0f, style: Stroke? = null) =
    withTransform({ rotate(degrees, Offset(x, y)) }) {
        drawOval(brush, Offset(x - rx, y - ry), Size(rx * 2, ry * 2), style = style ?: androidx.compose.ui.graphics.drawscope.Fill)
    }

private fun DrawScope.oval(x: Float, y: Float, rx: Float, ry: Float, color: Color, degrees: Float = 0f, style: Stroke? = null) =
    oval(x, y, rx, ry, SolidColor(color), degrees, style)

private fun DrawScope.tilted(x: Float, y: Float, degrees: Float, draw: DrawScope.() -> Unit) = withTransform({
    translate(x, y)
    rotate(degrees, Offset.Zero)
}, draw)

/** [skin] is the body's brush and [top] its light colour, for the parts of the body that sit in front of an accessory. */
internal fun DrawScope.drawAccessory(accessory: MascotAccessory, body: MascotBody, skin: Brush, top: Color) {
    when (accessory) {
        MascotAccessory.None -> {}
        MascotAccessory.Cap -> cap(body)
        MascotAccessory.Glasses -> glasses(body)
        MascotAccessory.Antenna -> antenna(body)
        MascotAccessory.Headphones -> {
            headphones(body)
            // The floating pixel stays in front of the band.
            if (body == MascotBody.Orbit) drawRoundRect(top, Offset(78f, 8f), Size(14f, 14f), CornerRadius(4f, 4f))
            if (body == MascotBody.Lifted) drawRoundRect(top, Offset(66f, 12f), Size(22f, 22f), CornerRadius(6f, 6f))
        }
        MascotAccessory.Crown -> if (body == MascotBody.Sprout) sproutCrown(skin) else crown(body)
        MascotAccessory.Bow -> bow(body)
    }
}

/** A cap over the whole head. */
private fun DrawScope.cap(body: MascotBody) {
    // centre x, rim y, width, top y
    val (x, rim, width, peak) = when (body) {
        MascotBody.Pix -> floatArrayOf(50f, 33f, 74f, 7f)
        MascotBody.Neko -> floatArrayOf(50f, 36f, 73f, 13f)
        MascotBody.Orbit -> floatArrayOf(50f, 33f, 68f, 7f)
        MascotBody.Sprout -> floatArrayOf(50f, 41f, 64f, 21f)
        MascotBody.Nimbus -> floatArrayOf(50f, 35f, 56f, 8f)
        MascotBody.Bolt -> floatArrayOf(50f, 33f, 80f, 0f)
        MascotBody.Helmet -> floatArrayOf(50f, 36f, 71f, 6f)
        MascotBody.Visor -> floatArrayOf(50f, 38f, 76f, 21f)
        MascotBody.Lifted -> floatArrayOf(40f, 47f, 54f, 9f)
    }
    val w = width / 2
    val h = rim - peak
    tilted(x, rim, 0f) {
        fill(vertical(-h, 0f, 0xFFFF5A76, 0xFFD40F3C)) {
            moveTo(-w, 0f); cubicTo(-w * 1.02f, -h * 1.3f, w * 1.02f, -h * 1.3f, w, 0f); quadraticTo(0f, -7f, -w, 0f)
        }
        fill(CAP_DARK) {
            moveTo(-w * 0.15f, -4f)
            cubicTo(w * 0.6f, -10f, w * 1.25f, -3f, w * 1.3f, 5f)
            cubicTo(w * 0.9f, 0f, w * 0.35f, -1f, -w * 0.15f, -4f)
        }
        line(Color(0xFFB80F37), 1.2f) { moveTo(0f, -h * 0.96f); quadraticTo(w * 0.5f, -h * 0.75f, w * 0.5f, -5f) }
        oval(0f, -h * 0.97f, 3.4f, 2.2f, CAP_DARK)
        oval(-w * 0.55f, -h * 0.55f, w * 0.17f, h * 0.08f, Color.White.copy(alpha = 0.45f), -34f)
    }
}

/** A ring of gold around the leaf, which rises out of the middle. */
private fun DrawScope.sproutCrown(skin: Brush) {
    oval(50f, 25f, 17f, 6f, Color(0xFF9A6500))
    drawArc(GOLD_TIP, 194.4f, 151.2f, false, Offset(33f, 19f), Size(34f, 12f), style = Stroke(2.6f, cap = StrokeCap.Round))
    clipRect(0f, 0f, 100f, 33f) {
        fill(skin) {
            moveTo(50f, 26f); cubicTo(50f, 10f, 60f, 4f, 76f, 5f); cubicTo(75f, 19f, 65f, 26f, 50f, 26f); close()
        }
        drawRoundRect(skin, Offset(47f, 18f), Size(6f, 18f), CornerRadius(3f, 3f))
    }
    fill(vertical(16f, 38f, 0xFFFFE37A, 0xFFF5A800)) {
        moveTo(33f, 32f)
        quadraticTo(29.5f, 23f, 31f, 14f); quadraticTo(35f, 22f, 38f, 24f); quadraticTo(41f, 23f, 42f, 18f)
        quadraticTo(45f, 31f, 50f, 31f); quadraticTo(55f, 31f, 58f, 18f); quadraticTo(59f, 23f, 62f, 24f)
        quadraticTo(65f, 22f, 69f, 14f); quadraticTo(70.5f, 23f, 67f, 32f); quadraticTo(50f, 43f, 33f, 32f)
        close()
    }
    line(GOLD_DARK, 2.4f) { moveTo(33.5f, 31f); quadraticTo(50f, 41.5f, 66.5f, 31f) }
    listOf(31f to 13f, 42f to 17f, 58f to 17f, 69f to 13f).forEach { (x, y) -> drawCircle(GOLD_TIP, 2.3f, Offset(x, y)) }
    oval(50f, 35f, 2f, 2.6f, GEM)
}

private fun DrawScope.crown(body: MascotBody) {
    val f = body.fit
    // Neko wears it on an ear; Bolt beside its knob.
    val (x, y, degrees) = when (body) {
        MascotBody.Neko -> Triple(77f, 15f, 8f)
        MascotBody.Bolt -> Triple(27f, 20f, -8f)
        else -> Triple(f.cx, f.top + 4f, 8f)
    }
    val w = when (body) { MascotBody.Neko -> 11.5f; MascotBody.Bolt -> 13f; else -> f.width * 0.36f }
    val h = when (body) { MascotBody.Neko -> 14f; MascotBody.Bolt -> 13f; else -> f.width * 0.34f }
    tilted(x, y, degrees) {
        fill(vertical(-h, 2f, 0xFFFFE37A, 0xFFF5A800)) {
            moveTo(-w, -1f)
            quadraticTo(-w * 1.2f, -h * 0.6f, -w * 1.08f, -h * 0.92f)
            quadraticTo(-w * 0.75f, -h * 0.3f, -w * 0.45f, -h * 0.55f)
            quadraticTo(-w * 0.15f, -h * 0.8f, 0f, -h * 1.2f)
            quadraticTo(w * 0.15f, -h * 0.8f, w * 0.45f, -h * 0.55f)
            quadraticTo(w * 0.75f, -h * 0.3f, w * 1.08f, -h * 0.92f)
            quadraticTo(w * 1.2f, -h * 0.6f, w, -1f)
            quadraticTo(0f, h * 0.28f, -w, -1f)
        }
        line(GOLD_DARK, 2.4f) { moveTo(-w * 0.95f, -2f); quadraticTo(0f, h * 0.14f, w * 0.95f, -2f) }
        listOf(-w * 1.08f to -h * 0.95f, 0f to -h * 1.22f, w * 1.08f to -h * 0.95f)
            .forEach { (px, py) -> drawCircle(GOLD_TIP, 2.3f, Offset(px, py)) }
        oval(0f, -h * 0.33f, 2f, 2.8f, GEM)
    }
}

private fun DrawScope.antenna(body: MascotBody) {
    if (body == MascotBody.Bolt) { // Bolt has a stalk already: light up its knob.
        oval(50f, 8f, 8.2f, 8.2f, PINK)
        oval(48f, 5f, 2f, 1.5f, PINK_LIGHT, -34f)
        return
    }
    val sprout = body == MascotBody.Sprout // beside the leaf, bending the other way
    val x = if (sprout) 32f else body.fit.cx
    val y = if (sprout) 31f else body.fit.top
    val tip = max(6f, y - 9f)
    val side = if (sprout) -1f else 1f
    line(SLATE, 3f) { moveTo(x, y + 2f); cubicTo(x - 5f * side, y - 3f, x - 2f * side, tip + 1f, x + 6f * side, tip) }
    oval(x, y + 2f, 5f, 2.2f, SLATE)
    oval(x + 7f * side, tip, 5.2f, 4.8f, PINK)
    oval(x + 7f * side - 1.6f, tip - 1.6f, 1.7f, 1.2f, PINK_LIGHT, -34f)
}

private fun DrawScope.headphones(body: MascotBody) {
    val f = body.fit
    val over = when (body) { MascotBody.Neko -> 9f; MascotBody.Sprout -> 26f; MascotBody.Bolt -> 20f; else -> f.top }
    val top = max(4f, over - 6f)
    val mid = (f.left + f.right) / 2
    val band: Path.() -> Unit = {
        moveTo(f.left + 1f, f.ear - 7f)
        cubicTo(f.left - 3f, top + 8f, f.left + 16f, top, mid, top)
        cubicTo(f.right - 16f, top, f.right + 3f, top + 8f, f.right - 1f, f.ear - 7f)
    }
    line(SLATE, 5f, band)
    line(Color.White.copy(alpha = 0.14f), 1.4f, band)
    listOf(f.left to -1f, f.right to 1f).forEach { (x, d) ->
        oval(x, f.ear, 7f, 12.5f, SLATE, d * -5.7f)
        oval(x + d * 2f, f.ear, 4f, 9f, vertical(f.ear - 9f, f.ear + 9f, 0xFFFF7A91, 0xFFE5294F), d * -5.7f)
        oval(x + d * 1.2f, f.ear - 4f, 1.3f, 2.6f, Color.White.copy(alpha = 0.55f), d * -5.7f)
    }
}

private fun DrawScope.glasses(body: MascotBody) {
    val f = body.fit
    val m = body.face + 12f
    listOf(38.5f to -1f, 61.5f to 1f).forEach { (x, d) ->
        oval(x, m, 9.4f, 9f, Color.White.copy(alpha = 0.16f), d * 4.6f)
        oval(x, m, 9.4f, 9f, Color.White, d * 4.6f, Stroke(2.3f))
        withTransform({ rotate(d * 4.6f, Offset(x, m)) }) {
            val glint = Rect(x - 7.4f, m - 6.2f, x + 7.4f, m + 6.2f)
            drawArc(Color.White.copy(alpha = 0.7f), 200.5f, 51.6f, false, glint.topLeft, glint.size, style = Stroke(1.4f, cap = StrokeCap.Round))
        }
        line(Color.White, 2.2f) {
            moveTo(x + d * 9.2f, m - 2f); quadraticTo(x + d * 16f, m - 6f, if (d < 0) f.left + 1f else f.right - 1f, m - 3f)
        }
    }
    line(Color.White, 2.3f) { moveTo(47.7f, m - 2f); quadraticTo(50f, m - 5f, 52.3f, m - 2f) }
}

private fun DrawScope.bow(body: MascotBody) {
    val f = body.fit
    val side = if (body == MascotBody.Orbit || body == MascotBody.Lifted) -1f else 1f
    val x = when (body) { MascotBody.Bolt, MascotBody.Neko -> 77f; MascotBody.Visor -> 76f; else -> f.cx + side * f.width * 0.3f }
    val y = when (body) {
        MascotBody.Bolt -> 17f
        MascotBody.Neko -> 21f
        MascotBody.Visor -> f.top - 1f
        MascotBody.Sprout -> f.top
        else -> f.top + 3f
    }
    val k = when (body) { MascotBody.Bolt, MascotBody.Neko -> 1f; MascotBody.Visor -> 0.85f; else -> max(0.85f, f.width / 52f) }
    withTransform({
        translate(x, y)
        rotate(side * 16f, Offset.Zero)
        scale(k, k, Offset.Zero)
    }) {
        listOf(-1f, 1f).forEach { d ->
            fill(Color(0xFFE23E8C)) { // ribbon tail
                moveTo(d, 1f); cubicTo(d * 3f, 6f, d * 9f, 6f, d * 9f, 13f); cubicTo(d * 5f, 11f, d, 10f, 0f, 3f)
            }
            fill(vertical(-10f, 8f, 0xFFFF86C3, 0xFFF4398F)) {
                moveTo(0f, 0f); cubicTo(d * 4f, -10f, d * 16f, -12f, d * 15f, -2f); cubicTo(d * 17f, 8f, d * 6f, 9f, 0f, 0f)
            }
            line(Color(0xFFC2347A), 1.3f) { moveTo(d * 3f, 0f); quadraticTo(d * 7f, -3f, d * 11f, -3f) }
        }
        oval(0f, 0f, 3.8f, 4.6f, Color(0xFFD13680))
        oval(-1f, -1.5f, 1.1f, 1.5f, Color.White.copy(alpha = 0.5f))
    }
}
