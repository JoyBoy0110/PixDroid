package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PermissionsScreenTest {
    @Test
    fun itemsAreUniqueAndCoverTheEssentials() {
        val ids = setupItems().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(listOf("mic", "contacts", "phone", "calendar", "listener", "overlay", "accessibility", "assistant").all { it in ids })
    }

    @Test
    fun everyItemCanBeActedOn() {
        assertTrue(setupItems().all { it.runtime.isNotEmpty() || it.settings != null })
    }
}
