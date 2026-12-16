package io.pixdroid.feature.chat.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class CalendarCardTest {
    private val marker = """<pixcal>[{"t":"Movie","s":"2026-12-17T17:30:00","e":"2026-12-17T20:30:00","l":"Planet"},{"t":"Party","s":"2026-12-17T20:00:00","e":"2026-12-17T22:00:00"},{"t":"Vacation","s":"2026-12-17T00:00:00","e":"2026-12-18T00:00:00","ad":true}]</pixcal>"""

    @Test
    fun splitsTextAndEvents() {
        val (text, events) = splitCalendarCard("On Thursday you have a movie.\n\n$marker")
        assertEquals("On Thursday you have a movie.", text)
        assertEquals(3, events.size)
        assertEquals("Movie", events[0].title)
        assertTrue(events[2].allDay)
    }

    @Test
    fun plainRepliesAreUntouched() {
        val (text, events) = splitCalendarCard("Nothing special")
        assertEquals("Nothing special", text)
        assertTrue(events.isEmpty())
    }

    @Test
    fun brokenMarkerIsHidden() {
        assertEquals("Hi", stripCalendarCard("Hi\n\n<pixcal>[{oops"))
        assertEquals("Hi", stripCalendarCard("Hi\n\n<pixcal>not json</pixcal>"))
    }

    @Test
    fun agendaIsSortedAndSkipsAllDay() {
        val (_, events) = splitCalendarCard("x\n\n$marker")
        val items = agendaForDay(events, LocalDate.of(2026, 12, 17))
        assertEquals(listOf("Movie", "Party"), items.map { it.event.title })
        assertEquals(17 * 60 + 30, items[0].fromMin)
    }

    @Test
    fun durationsReadNaturally() {
        assertEquals("3h", durationText(180))
        assertEquals("45m", durationText(45))
        assertEquals("1h 30m", durationText(90))
    }

    @Test
    fun allDayEventShowsOnItsDay() {
        val (_, events) = splitCalendarCard("x\n\n$marker")
        assertTrue(onDay(events[2], LocalDate.of(2026, 12, 17)))
        assertTrue(!onDay(events[2], LocalDate.of(2026, 12, 18)))
    }

    @Test
    fun allDayRangeCoversEachDayOnce() {
        val (_, events) = splitCalendarCard("""x<pixcal>[{"t":"Trip","s":"2026-12-17T00:00:00","e":"2026-12-19T00:00:00","ad":true}]</pixcal>""")
        assertEquals(listOf(LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18)), daysOf(events))
    }
}
