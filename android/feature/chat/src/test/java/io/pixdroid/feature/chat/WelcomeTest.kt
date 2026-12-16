package io.pixdroid.feature.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WelcomeTest {
    @Test fun dayParts() {
        assertEquals(DayPart.MORNING, dayPartOf(8))
        assertEquals(DayPart.AFTERNOON, dayPartOf(13))
        assertEquals(DayPart.EVENING, dayPartOf(19))
        assertEquals(DayPart.NIGHT, dayPartOf(2))
        assertEquals(DayPart.NIGHT, dayPartOf(23))
    }

    @Test fun welcomeBackOnlyAfterGap() {
        val now = 100_000_000_000L
        assertFalse(shouldWelcomeBack(null, now))
        assertFalse(shouldWelcomeBack(now - 1000, now))
        assertTrue(shouldWelcomeBack(now - WELCOME_BACK_GAP_MS - 1, now))
        assertFalse(shouldWelcomeBack(now + 5, now)) // user wrote since opening
    }
}
