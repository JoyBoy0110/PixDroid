package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReviewCardTest {
    @Test
    fun `time validation`() {
        assertTrue(isValidTime("08:00"))
        assertTrue(isValidTime("23:59"))
        listOf("8:00", "24:00", "12:60", "", "ab:cd").forEach { assertFalse(isValidTime(it), it) }
    }

    @Test
    fun `section ids match the names the backend understands`() {
        assertEquals(
            listOf("calendar", "notifications", "memory", "weather", "now_playing"),
            REVIEW_SECTIONS.map { it.first }
        )
    }
}
