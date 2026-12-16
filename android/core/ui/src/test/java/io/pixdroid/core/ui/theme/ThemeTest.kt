package io.pixdroid.core.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThemeTest {
    @Test
    fun `hex parsing accepts 6 digits with or without hash`() {
        assertEquals(Color(0xFFFF8800), AccentPresets.parseHex("#FF8800"))
        assertEquals(Color(0xFF00D4FF), AccentPresets.parseHex("00d4ff"))
    }

    @Test
    fun `hex parsing rejects bad input`() {
        listOf("", "#FFF", "#GG0000", "#FF88001", "red").forEach { assertNull(AccentPresets.parseHex(it), it) }
    }

    @Test
    fun `resolve knows presets and custom hex but not dynamic`() {
        assertNotNull(AccentPresets.resolve("purple"))
        assertEquals(Color(0xFF123456), AccentPresets.resolve("#123456"))
        assertNull(AccentPresets.resolve(AccentPresets.DYNAMIC))
        assertNull(AccentPresets.resolve("nonsense"))
    }

    @Test
    fun `text on the accent is readable for every preset in both modes`() {
        AccentPresets.presets.forEach { (_, c) ->
            listOf(true, false).forEach { dark ->
                val p = PixPalette.of(dark, c)
                val lighter = maxOf(p.accent.luminance(), p.onAccent.luminance()) + 0.05f
                val darker = minOf(p.accent.luminance(), p.onAccent.luminance()) + 0.05f
                assertTrue(lighter / darker >= 3f, "contrast too low for $c dark=$dark")
            }
        }
    }

    @Test
    fun `light palette is light and dark palette is dark`() {
        val light = PixPalette.of(false, Color(0xFF00D4FF))
        val dark = PixPalette.of(true, Color(0xFF00D4FF))
        assertTrue(light.background.luminance() > 0.8f && light.textPrimary.luminance() < 0.1f)
        assertTrue(dark.background.luminance() < 0.05f && dark.textPrimary.luminance() > 0.8f)
        assertTrue(light.accent.luminance() < Color(0xFF00D4FF).luminance(), "bright accents are deepened on light")
    }
}
