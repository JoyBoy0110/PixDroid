package io.pixdroid.reminders

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.pixdroid.core.ui.component.PixMood
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.widget.mascotFor

/** The reminder card shared by the pop-up and the lock screen: Pix on the edge, big text, big buttons. */
internal fun reminderCard(
    context: Context,
    title: String,
    message: String,
    time: String,
    more: Int,
    accent: Int,
    landscape: Boolean,
    scale: Float,
    onDone: () -> Unit,
    onSnooze: () -> Unit,
): View {
    val d = context.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val sk = io.pixdroid.widget.skinOf(context)
    val onAccent = if (Color.luminance(accent) > 0.35f) Color.parseColor("#0B1030") else Color.WHITE
    // Tonal fill for the second button, tinted by the text colour so it suits every design style.
    val fill = (sk.text and 0x00FFFFFF) or 0x1F000000

    val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(if (landscape) 40 else 64), dp(22), dp(20))
        // Hebrew reminders mirror the card.
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        if (message.firstOrNull { Character.isLetter(it) }?.let { Character.getDirectionality(it) }.let {
                it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
            }
        ) layoutDirection = View.LAYOUT_DIRECTION_RTL
        background = GradientDrawable().apply {
            cornerRadius = dp(32).toFloat()
            // The card follows the app's design style (classic, refined, liquid glass, minimal) and light/dark.
            when (sk.style) {
                DesignStyle.CLASSIC -> setColor(Color.parseColor(if (sk.dark) "#FF121838" else "#FFFFFFFF"))
                DesignStyle.REFINED -> setColor(if (sk.dark) Color.parseColor("#FA1D1E25") else Color.WHITE)
                DesignStyle.GLASS -> {
                    colors = if (sk.dark) intArrayOf(Color.parseColor("#F02B2860"), Color.parseColor("#F0161A3B")) else intArrayOf(Color.parseColor("#F5FFFFFF"), Color.parseColor("#F0DCE6FF"))
                    orientation = GradientDrawable.Orientation.TOP_BOTTOM
                    setStroke(dp(1), if (sk.dark) Color.parseColor("#80FFFFFF") else Color.WHITE)
                }
                DesignStyle.MINIMAL -> {
                    setColor(if (sk.dark) Color.BLACK else Color.WHITE)
                    setStroke(dp(1), if (sk.dark) Color.parseColor("#33FFFFFF") else Color.parseColor("#22000000"))
                }
            }
        }
    }
    fun line(text: String, sp: Float, color: Int, top: Int = 0) = TextView(context).apply {
        this.text = text; textSize = sp; setTextColor(color); gravity = Gravity.START
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setPadding(0, dp(top), 0, 0)
        card.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
    line("$time  ·  $title", 14f * scale, sk.textSoft)
    line(message, (if (landscape) 26f else 34f) * scale, sk.text, 6).apply {
        typeface = Typeface.DEFAULT_BOLD
        maxLines = if (landscape) 3 else 6; ellipsize = TextUtils.TruncateAt.END
    }
    if (more > 0) line("$more more after this", 14f * scale, sk.textSoft, 8)

    fun button(label: String, filled: Boolean, onClick: () -> Unit) = Button(context).apply {
        text = label; textSize = 16f * scale; isAllCaps = false; typeface = Typeface.DEFAULT_BOLD
        stateListAnimator = null
        setTextColor(if (filled) onAccent else sk.text)
        background = GradientDrawable().apply { cornerRadius = dp(99).toFloat(); setColor(if (filled) accent else fill) }
        setOnClickListener { onClick() }
    }
    val done = button("Done", true, onDone)
    val snooze = button("Snooze ${ReminderScheduler.SNOOZE_MINUTES} min", false, onSnooze)
    if (landscape) { // side by side, so the card stays short
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(snooze, LinearLayout.LayoutParams(0, dp((60 * scale).toInt()), 1f).apply { marginEnd = dp(12) })
            addView(done, LinearLayout.LayoutParams(0, dp((60 * scale).toInt()), 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
    } else {
        card.addView(done, LinearLayout.LayoutParams(-1, dp((64 * scale).toInt())).apply { topMargin = dp(20) })
        card.addView(snooze, LinearLayout.LayoutParams(-1, dp((56 * scale).toInt())).apply { topMargin = dp(10) })
    }

    val face = dp(if (landscape) 76 else 112)
    return FrameLayout(context).apply {
        addView(card, FrameLayout.LayoutParams(-1, -2).apply { topMargin = face / 2 })
        addView(ImageView(context).apply {
            setImageBitmap(mascotFor(context, PixMood.Surprised, face))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, FrameLayout.LayoutParams(face, face, Gravity.TOP or Gravity.START).apply { marginStart = dp(20) })
    }
}
