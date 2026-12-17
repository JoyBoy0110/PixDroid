package io.pixdroid.reminders

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * A glowing frame around the whole screen. "siri": a rainbow that slowly rotates around the edge,
 * "static": one steady colour. Sizes follow the screen, so it looks the same on a phone, a fold or a tablet.
 */
class ReminderGlowView(
    context: Context,
    private val animated: Boolean,
    private val accent: Int,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val matrix = Matrix()
    private var shader: SweepGradient? = null
    private var angle = 0f
    private var pulse = 1f
    private var animator: ValueAnimator? = null

    private val siriColors = intArrayOf(
        0xFF4FD1E8.toInt(), 0xFF6C7BFF.toInt(), 0xFFB65CFF.toInt(), 0xFFFF5CA8.toInt(), 0xFFFFB04F.toInt(), 0xFF4FD1E8.toInt()
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shader = if (animated) SweepGradient(w / 2f, h / 2f, siriColors, null) else null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = if (animated) 5000 else 2400
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val v = it.animatedValue as Float
                angle = v
                pulse = 0.75f + 0.25f * kotlin.math.sin(Math.toRadians(v.toDouble() * (if (animated) 2 else 1))).toFloat()
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val base = minOf(w, h) * 0.012f           // stroke unit scales with the screen
        val radius = minOf(w, h) * 0.07f
        shader?.let { matrix.setRotate(angle, w / 2f, h / 2f); it.setLocalMatrix(matrix) }
        paint.shader = shader
        for (i in 0 until 7) {                    // layered strokes fake a soft glow without a blur
            val width = base * (1 + i * 1.6f)
            paint.strokeWidth = width
            val a = ((if (shader != null) 150 else 130) / (1 + i * 0.9f) * pulse).toInt().coerceIn(0, 255)
            if (shader == null) paint.color = Color.argb(a, Color.red(accent), Color.green(accent), Color.blue(accent))
            else paint.alpha = a
            val inset = width / 2f
            rect.set(inset, inset, w - inset, h - inset)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }
}
