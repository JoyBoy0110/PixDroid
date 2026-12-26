package io.pixdroid.assistant.actions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HolidayCopiesTest {
    @Test
    fun `a holiday listed by two calendars counts once`() {
        val copies = HolidayCopies()
        // title, begin, all day, calendar
        val events = listOf(
            listOf("not a daily", "1", "f", "army"), listOf("not a daily", "2", "f", "army"), listOf("Vacation", "3", "t", "me"),
            listOf("New Year's Eve", "3", "t", "en"), listOf("New Year's Eve", "3", "t", "he"),
            listOf("New Year's Day", "4", "t", "en"), listOf("New Year's Day", "4", "t", "he"),
        )
        assertEquals(5, events.count { (t, b, ad, c) -> !copies.isCopy(t, b.toLong(), b.toLong() + 1, ad == "t", c) })
    }

    @Test
    fun `repeats in one calendar and timed events stay`() {
        val copies = HolidayCopies()
        assertEquals(false, copies.isCopy("Off", 1, 2, true, "me"))
        assertEquals(false, copies.isCopy("Off", 1, 2, true, "me"))
        assertEquals(false, copies.isCopy("Call", 1, 2, false, "a"))
        assertEquals(false, copies.isCopy("Call", 1, 2, false, "b"))
    }
}
