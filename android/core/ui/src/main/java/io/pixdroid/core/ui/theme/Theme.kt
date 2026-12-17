package io.pixdroid.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private fun schemeFor(p: PixPalette): ColorScheme {
    val onSecondary = PixPalette.onColor(ElectricPurple)
    val base = if (p.dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accent.copy(alpha = 0.15f),
        onPrimaryContainer = p.accent,
        secondary = ElectricPurple,
        onSecondary = onSecondary,
        secondaryContainer = ElectricPurple.copy(alpha = 0.15f),
        onSecondaryContainer = ElectricPurple,
        tertiary = AccentPink,
        onTertiary = PixPalette.onColor(AccentPink),
        background = p.background,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.card,
        onSurfaceVariant = p.textPrimary.copy(alpha = 0.70f),
        outline = p.glassBorder,
        outlineVariant = p.glass,
        error = DisconnectedRed,
        onError = Color.White,
    )
}

private val FuturisticShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun PixDroidTheme(
    content: @Composable () -> Unit
) {
    val choice by ThemeSettings.choice.collectAsState()
    val dark = when (choice.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val accent = when {
        choice.accent == AccentPresets.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)).primary
        else -> AccentPresets.resolve(choice.accent) ?: NeonCyanBase
    }
    val palette = remember(dark, accent, choice.style) { PixPalette.of(dark, accent, choice.style) }
    CompositionLocalProvider(LocalPixPalette provides palette, LocalDesignStyle provides choice.style) {
        MaterialTheme(
            colorScheme = schemeFor(palette),
            typography = Typography,
            shapes = FuturisticShapes,
            content = content
        )
    }
}
