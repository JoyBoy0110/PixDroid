package io.pixdroid.core.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Every mode-dependent colour in one place. Built from the mode (dark/light) and the accent. */
data class PixPalette(
    val dark: Boolean,
    val accent: Color,
    val onAccent: Color,
    val background: Color,
    val surface: Color,
    val card: Color,
    val textPrimary: Color,
    val glass: Color,
    val glassBorder: Color
) {
    companion object {
        /** Text colour with enough contrast on [accent]. */
        fun onColor(accent: Color): Color = if (accent.luminance() > 0.35f) Color(0xFF050510) else Color.White

        fun of(dark: Boolean, accent: Color): PixPalette = if (dark) {
            PixPalette(
                dark = true, accent = accent, onAccent = onColor(accent),
                background = Color(0xFF050510), surface = Color(0xFF0F0F23), card = Color(0xFF141428),
                textPrimary = Color(0xFFF0F0FF),
                glass = Color(0x14FFFFFF), glassBorder = Color(0x1FFFFFFF)
            )
        } else {
            PixPalette(
                dark = false, accent = accent.darkenForLight(), onAccent = onColor(accent.darkenForLight()),
                background = Color(0xFFF6F7FC), surface = Color(0xFFFFFFFF), card = Color(0xFFECEEF8),
                textPrimary = Color(0xFF12131F),
                glass = Color(0x0F000000), glassBorder = Color(0x1F000000)
            )
        }
    }
}

/** Bright accents (like cyan) are unreadable as text on a light background, so deepen them a little. */
internal fun Color.darkenForLight(): Color {
    if (luminance() <= 0.30f) return this
    val k = 0.72f
    return Color(red * k, green * k, blue * k, alpha)
}

val LocalPixPalette = staticCompositionLocalOf { PixPalette.of(dark = true, accent = NeonCyanBase) }
