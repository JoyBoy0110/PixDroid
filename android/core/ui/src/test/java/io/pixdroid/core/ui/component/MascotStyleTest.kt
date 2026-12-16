package io.pixdroid.core.ui.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MascotStyleTest {
    @Test fun idsAreUnique() {
        assertEquals(MASCOT_PALETTES.size, MASCOT_PALETTES.map { it.id }.toSet().size)
        assertEquals(MascotAccessory.entries.size, MascotAccessory.entries.map { it.id }.toSet().size)
    }

    @Test fun unknownIdsFallBackToDefaults() {
        assertEquals("cyan", mascotPalette("nope").id)
        assertEquals("cyan", mascotPalette(null).id)
        assertEquals(MascotAccessory.None, MascotAccessory.fromId("nope"))
        assertEquals(MascotAccessory.Crown, MascotAccessory.fromId("crown"))
    }

    @Test fun styleResolvesItsPalette() {
        assertTrue(MascotStyle("pink").palette.name == "Pink")
    }
}
