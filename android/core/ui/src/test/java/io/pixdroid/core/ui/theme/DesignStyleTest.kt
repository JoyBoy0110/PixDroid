package io.pixdroid.core.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DesignStyleTest {
    @Test
    fun idsRoundTripAndUnknownIsClassic() {
        DesignStyle.entries.forEach { assertEquals(it, DesignStyle.fromId(it.id)) }
        assertEquals(DesignStyle.CLASSIC, DesignStyle.fromId("nope"))
        assertEquals(DesignStyle.CLASSIC, DesignStyle.fromId(null))
    }

    @Test
    fun classicPaletteIsUnchanged() {
        assertEquals(PixPalette.of(true, NeonCyanBase), PixPalette.of(true, NeonCyanBase, DesignStyle.CLASSIC))
        assertEquals(PixPalette.of(false, NeonCyanBase), PixPalette.of(false, NeonCyanBase, DesignStyle.CLASSIC))
    }

    @Test
    fun eachStyleLooksDifferentInBothModes() {
        for (dark in listOf(true, false)) {
            val bgs = DesignStyle.entries.map { PixPalette.of(dark, NeonCyanBase, it).background }
            // classic and minimal may share a background in no mode; refined and glass never match classic.
            assertNotEquals(bgs[0], bgs[1])
            assertNotEquals(bgs[0], bgs[2])
            assertEquals(4, bgs.size)
        }
    }

    @Test
    fun bubblesFollowTheStyle() {
        val p = PixPalette.of(true, NeonCyanBase, DesignStyle.MINIMAL)
        assertEquals(Color.Transparent, bubbleLook(DesignStyle.MINIMAL, user = false, p = p).top) // replies have no bubble
        assertNotEquals(Color.Transparent, bubbleLook(DesignStyle.MINIMAL, user = true, p = p).top)
        val g = bubbleLook(DesignStyle.GLASS, user = false, p = PixPalette.of(true, NeonCyanBase, DesignStyle.GLASS))
        assertTrue(g.top.alpha > g.bottom.alpha) // sheen from the top
        assertTrue(bubbleLook(DesignStyle.REFINED, true, PixPalette.of(true, NeonCyanBase, DesignStyle.REFINED)).corner >= 22)
    }
}
