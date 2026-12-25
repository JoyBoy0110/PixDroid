package io.pixdroid.widget

import android.content.Context
import android.content.res.Configuration
import android.widget.RemoteViews
import io.pixdroid.R
import io.pixdroid.brief.Part
import io.pixdroid.brief.partOf
import io.pixdroid.brief.tintFor
import io.pixdroid.core.ui.theme.AccentPresets
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.prefs.PixPrefs

/** Background of the style plus the time-of-day wash, for any widget with widget_root and widget_wash. */
fun RemoteViews.applySkin(sk: Skin) {
    setInt(R.id.widget_root, "setBackgroundResource", sk.bgRes)
    setImageViewResource(R.id.widget_wash, sk.washRes)
    setInt(R.id.widget_wash, "setColorFilter", sk.tint)
    setInt(R.id.widget_wash, "setImageAlpha", sk.washAlpha)
}

/** The app's theme (mode, accent, design style) for surfaces Compose cannot reach: widgets and classic Views. */
data class Skin(
    val dark: Boolean,
    val style: DesignStyle,
    val accent: Int,
    val text: Int,
    val textSoft: Int,
    val bgRes: Int,
    val pillRes: Int,
    /** Fill of an inner card; 0 for the style without boxes. */
    val card: Int,
    /** The time-of-day colour, laid over the background with [washRes] at [washAlpha] (0 to 255). */
    val tint: Int,
    val washRes: Int,
    val washAlpha: Int,
)

fun styleKey(style: DesignStyle, dark: Boolean): String = "${style.id}_${if (dark) "dark" else "light"}"

fun skinOf(context: Context, part: Part = partOf(java.time.LocalTime.now().hour)): Skin {
    val p = PixPrefs.from(context)
    val dark = when (p.themeMode) {
        "light" -> false
        "system" -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        else -> true
    }
    val style = DesignStyle.fromId(p.designStyle)
    val accent = AccentPresets.resolve(p.themeAccent)?.let { androidx.compose.ui.graphics.Color(it.value).let { c -> android.graphics.Color.argb(255, (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()) } }
        ?: 0xFF22D3EE.toInt()
    val key = styleKey(style, dark)
    val bg = when (key) {
        "classic_dark" -> R.drawable.widget_bg_classic_dark
        "classic_light" -> R.drawable.widget_bg_classic_light
        "refined_dark" -> R.drawable.widget_bg_refined_dark
        "refined_light" -> R.drawable.widget_bg_refined_light
        "glass_dark" -> R.drawable.widget_bg_glass_dark
        "glass_light" -> R.drawable.widget_bg_glass_light
        "minimal_dark" -> R.drawable.widget_bg_minimal_dark
        else -> R.drawable.widget_bg_minimal_light
    }
    val pill = when (key) {
        "classic_dark" -> R.drawable.widget_pill_classic_dark
        "classic_light" -> R.drawable.widget_pill_classic_light
        "refined_dark" -> R.drawable.widget_pill_refined_dark
        "refined_light" -> R.drawable.widget_pill_refined_light
        "glass_dark" -> R.drawable.widget_pill_glass_dark
        "glass_light" -> R.drawable.widget_pill_glass_light
        "minimal_dark" -> R.drawable.widget_pill_minimal_dark
        else -> R.drawable.widget_pill_minimal_light
    }
    val tint = tintFor(part)
    val card = when (style) {
        DesignStyle.CLASSIC -> if (dark) 0x14FFFFFF else 0x0D141E46
        DesignStyle.REFINED -> if (dark) 0xFF2A2C35.toInt() else (tint and 0x00FFFFFF) or (0x2E shl 24)
        DesignStyle.GLASS -> if (dark) 0x24FFFFFF else 0x8CFFFFFF.toInt()
        DesignStyle.MINIMAL -> 0
    }
    val (washRes, washAlpha) = when (style) {
        DesignStyle.CLASSIC -> R.drawable.widget_wash_top to 140
        DesignStyle.REFINED -> R.drawable.widget_wash_flat to 51
        DesignStyle.GLASS -> R.drawable.widget_wash_glass to 190
        DesignStyle.MINIMAL -> R.drawable.widget_wash_flat to 0
    }
    return Skin(
        dark, style,
        // Minimal has no wash, so the time of day shows in its accent instead.
        accent = if (style == DesignStyle.MINIMAL) tint else accent,
        text = if (dark) 0xFFFFFFFF.toInt() else 0xFF12131F.toInt(),
        textSoft = if (dark) 0xB3FFFFFF.toInt() else 0x9912131F.toInt(),
        bgRes = bg, pillRes = pill, card = card, tint = tint, washRes = washRes, washAlpha = washAlpha,
    )
}
