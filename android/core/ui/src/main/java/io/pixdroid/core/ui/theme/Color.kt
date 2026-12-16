package io.pixdroid.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

// ─── Fixed palette (not mode dependent) ───────────────────────
val NeonCyanBase = Color(0xFF00D4FF)
val ElectricPurple = Color(0xFFA855F7)
val AccentPink = Color(0xFFEC4899)

val ConnectedGreen = Color(0xFF22C55E)
val ReconnectingYellow = Color(0xFFFBBF24)
val DisconnectedRed = Color(0xFFEF4444)

val GradientPurple = Color(0xFF7C3AED)
val GradientPink = Color(0xFFDB2777)

// ─── Mode and accent dependent colours ────────────────────────
// These read the current palette, so every screen follows the theme chosen in Preferences.
val DeepBlack: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.background
val DarkSurface: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.surface
val DarkCard: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.card

val NeonCyan: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.accent
val GradientCyan: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.accent
/** Text and icons placed on top of the accent colour. */
val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.onAccent

val GlassWhite: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.glass
val GlassBorder: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.glassBorder

val UserBubble: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.accent.copy(alpha = 0.10f)
val UserBubbleBorder: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.accent.copy(alpha = 0.20f)
val AgentBubble: Color @Composable @ReadOnlyComposable get() = ElectricPurple.copy(alpha = if (LocalPixPalette.current.dark) 0.08f else 0.10f)
val AgentBubbleBorder: Color @Composable @ReadOnlyComposable get() = ElectricPurple.copy(alpha = 0.15f)

val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.textPrimary
val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.textPrimary.copy(alpha = 0.70f)
val TextTertiary: Color @Composable @ReadOnlyComposable get() = LocalPixPalette.current.textPrimary.copy(alpha = 0.40f)
