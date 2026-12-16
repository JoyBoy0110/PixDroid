package io.pixdroid.prefs

import io.pixdroid.core.ui.component.MascotAccessory
import io.pixdroid.core.ui.component.MASCOT_PALETTES
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppIconsTest {
    @Test fun idsAreUniqueAndKnown() {
        assertEquals(APP_ICONS.size, APP_ICONS.map { it.id }.toSet().size)
        APP_ICONS.forEach {
            assertTrue(MASCOT_PALETTES.any { p -> p.id == it.paletteId }, it.id)
            assertEquals(it.accessoryId, MascotAccessory.fromId(it.accessoryId).id.takeIf { a -> a == it.accessoryId } ?: "bad", it.id)
        }
    }

    @Test fun aliasNamesMatchTheManifest() {
        assertEquals("io.pixdroid.IconCyan", AppIcons.aliasName("cyan"))
        assertEquals("io.pixdroid.IconGraphite", AppIcons.aliasName("graphite"))
    }

    @Test fun validIds() {
        assertTrue(AppIcons.valid("crown"))
        assertFalse(AppIcons.valid("nope"))
        assertFalse(AppIcons.valid(null))
    }
}
