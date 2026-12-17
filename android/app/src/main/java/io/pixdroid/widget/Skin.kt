package io.pixdroid.widget

import android.content.Context
import android.content.res.Configuration
import io.pixdroid.R
import io.pixdroid.core.ui.theme.AccentPresets
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.prefs.PixPrefs

/** The app's theme (mode, accent, design style) for surfaces Compose cannot reach: widgets and classic Views. */
data class Skin(
    val dark: Boolean,
    val style: DesignStyle,
    val accent: Int,
    val text: Int,
    val textSoft: Int,
    val bgRes: Int,
    val pillRes: Int,
)

fun styleKey(style: DesignStyle, dark: Boolean): String = "${style.id}_${if (dark) "dark" else "light"}"

fun skinOf(context: Context): Skin {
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
    return Skin(
        dark, style, accent,
        text = if (dark) 0xFFFFFFFF.toInt() else 0xFF12131F.toInt(),
        textSoft = if (dark) 0xB3FFFFFF.toInt() else 0x9912131F.toInt(),
        bgRes = bg, pillRes = pill,
    )
}
