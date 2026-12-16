package io.pixdroid.core.ui.theme

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Accent choice: a preset id, "dynamic" (wallpaper colours) or a custom hex like "#FF8800". */
data class ThemeChoice(val mode: ThemeMode = ThemeMode.DARK, val accent: String = "cyan")

object AccentPresets {
    const val DYNAMIC = "dynamic"
    val presets: List<Pair<String, Color>> = listOf(
        "cyan" to Color(0xFF00D4FF),
        "purple" to Color(0xFFA855F7),
        "green" to Color(0xFF22C55E),
        "orange" to Color(0xFFFF8C42),
        "pink" to Color(0xFFEC4899),
        "red" to Color(0xFFEF4444),
    )

    /** Parses "#RRGGBB" or "RRGGBB"; null when invalid. */
    fun parseHex(text: String): Color? {
        val t = text.trim().removePrefix("#")
        if (t.length != 6 || !t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return Color(0xFF000000L or t.toLong(16))
    }

    /** The colour for [id], or null for "dynamic" and unknown values. */
    fun resolve(id: String): Color? =
        presets.firstOrNull { it.first == id }?.second ?: parseHex(id)
}

/** The app writes the user's theme choice here; PixDroidTheme observes it. */
object ThemeSettings {
    private val _choice = MutableStateFlow(ThemeChoice())
    val choice: StateFlow<ThemeChoice> = _choice.asStateFlow()

    fun set(choice: ThemeChoice) {
        _choice.value = choice
    }
}
