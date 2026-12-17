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

        fun of(dark: Boolean, accent: Color, style: DesignStyle): PixPalette {
            val base = of(dark, accent)
            return when (style) {
                DesignStyle.CLASSIC -> base
                // One UI feel: neutral greys, solid rounded cards, no outlines.
                DesignStyle.REFINED -> if (dark) base.copy(
                    background = Color(0xFF0E0F13), surface = Color(0xFF16171C), card = Color(0xFF1D1E25),
                    glass = Color(0xFF1D1E25), glassBorder = Color.Transparent,
                ) else base.copy(
                    background = Color(0xFFF1F2F6), surface = Color.White, card = Color.White,
                    glass = Color.White, glassBorder = Color.Transparent,
                )
                // Frosted sheets over a colourful backdrop with bright edges.
                DesignStyle.GLASS -> if (dark) base.copy(
                    background = Color(0xFF060713), card = Color(0x26FFFFFF),
                    glass = Color(0x24FFFFFF), glassBorder = Color(0x59FFFFFF),
                ) else base.copy(
                    background = Color(0xFFE6EBFA), card = Color(0x99FFFFFF),
                    glass = Color(0x8CFFFFFF), glassBorder = Color(0xE6FFFFFF),
                )
                DesignStyle.MINIMAL -> if (dark) base.copy(
                    background = Color.Black, surface = Color(0xFF0A0A0A), card = Color(0xFF111111),
                    glass = Color(0x0DFFFFFF), glassBorder = Color(0x14FFFFFF),
                ) else base.copy(
                    background = Color.White, surface = Color.White, card = Color(0xFFF5F5F7),
                    glass = Color(0x08000000), glassBorder = Color(0x14000000),
                )
            }
        }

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

/** The design style in force; PixDroidTheme provides it. */
val LocalDesignStyle = staticCompositionLocalOf { DesignStyle.CLASSIC }

/** Colours of a chat bubble in the current style: fill top, fill bottom, border. */
data class BubbleLook(val top: Color, val bottom: Color, val border: Color, val corner: Int)

fun bubbleLook(style: DesignStyle, user: Boolean, p: PixPalette): BubbleLook {
    val agentBase = Color(0xFFA855F7)
    return when (style) {
        DesignStyle.CLASSIC -> {
            val c = if (user) p.accent.copy(alpha = 0.10f) else agentBase.copy(alpha = if (p.dark) 0.08f else 0.10f)
            val b = if (user) p.accent.copy(alpha = 0.20f) else agentBase.copy(alpha = 0.15f)
            BubbleLook(c.copy(alpha = (c.alpha * 2.2f).coerceAtMost(0.30f)), c, b, 22)
        }
        // Solid, calm: your messages in the accent, replies on a plain card.
        DesignStyle.REFINED -> if (user) BubbleLook(p.accent.copy(alpha = 0.26f), p.accent.copy(alpha = 0.26f), Color.Transparent, 24)
            else BubbleLook(p.card, p.card, Color.Transparent, 24)
        // Sheen from the top edge and a bright rim, like a glass pane.
        DesignStyle.GLASS -> {
            val tint = if (user) p.accent else Color.White
            val a = if (p.dark) (if (user) 0.30f else 0.16f) else (if (user) 0.30f else 0.55f)
            BubbleLook(tint.copy(alpha = a + 0.10f), tint.copy(alpha = a * 0.5f), p.glassBorder, 26)
        }
        // No bubble for replies, a whisper of colour for yours.
        DesignStyle.MINIMAL -> if (user) BubbleLook(p.accent.copy(alpha = 0.14f), p.accent.copy(alpha = 0.14f), Color.Transparent, 20)
            else BubbleLook(Color.Transparent, Color.Transparent, Color.Transparent, 20)
    }
}
