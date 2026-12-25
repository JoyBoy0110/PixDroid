package io.pixdroid.brief

import io.pixdroid.widget.afterNext
import io.pixdroid.widget.nextUp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class BriefGlanceTest {
    private val brief = Brief(
        LocalDateTime.of(2026, 12, 25, 12, 41), Part.AFTERNOON, null, null, "Today",
        listOf(BriefEvent("09:00", "Gym", false), BriefEvent("14:00", "Dentist", false), BriefEvent("18:30", "Dinner", false)),
        true, "07:00" to "Tomorrow", emptyList(), "", 0, null, null,
    )

    @Test
    fun summaryAndNextUpSkipWhatIsOver() {
        assertEquals("2 things left today, the first at 14:00.", brief.summary())
        assertEquals("14:00" to "Dentist", nextUp(brief).let { it.big to it.title })
        assertEquals("18:30  Dinner", afterNext(brief))
    }

    @Test
    fun nextUpFallsBackToTheAlarm() {
        val b = brief.copy(events = emptyList())
        assertEquals("Nothing left today.", b.summary())
        assertEquals("07:00" to "Alarm", nextUp(b).let { it.big to it.title })
    }

    @Test
    fun anotherAppsAlarmIsNotCalledYours() {
        val night = brief.copy(events = emptyList(), part = Part.NIGHT, alarmFrom = AlarmSource("Reminder app", "x.y", false))
        assertEquals("Nothing left today. Reminder app has an alarm at 07:00.", night.summary())
        assertEquals("Reminder app", nextUp(night).title)
        val clock = night.copy(alarmFrom = AlarmSource("Clock", "c.k", true))
        assertEquals("Nothing left today. Your alarm is set for 07:00.", clock.summary())
        assertEquals("Alarm", nextUp(clock).title)
    }
}
