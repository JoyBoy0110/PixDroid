package io.pixdroid.reminders

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RemindersTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun readsTheLocalTimeTheModelSends() {
        assertEquals(ms("2026-12-17T17:00:00"), Reminders.parseLocal("2026-12-17T17:00:00", zone))
        assertEquals(ms("2026-12-17T17:00:00"), Reminders.parseLocal("2026-12-17T17:00", zone))
        assertNull(Reminders.parseLocal("tomorrow at five", zone))
    }

    @Test
    fun aReminderThatDoesNotRepeatHasNoNextTime() {
        assertNull(Reminders.nextTrigger(ms("2026-12-17T17:00:00"), "none", ms("2026-12-17T17:00:01"), zone))
    }

    @Test
    fun dailyKeepsTheWallClockTimeAndSkipsPastDays() {
        val next = Reminders.nextTrigger(ms("2026-12-10T07:30:00"), "daily", ms("2026-12-17T07:30:05"), zone)
        assertEquals(ms("2026-12-18T07:30:00"), next)
    }

    @Test
    fun weeklyComesBackOnTheSameWeekday() {
        // Friday 2026-12-18 16:00 fired; the next one is the following Friday.
        assertEquals(ms("2026-12-25T16:00:00"), Reminders.nextTrigger(ms("2026-12-18T16:00:00"), "weekly", ms("2026-12-18T16:00:05"), zone))
    }

    @Test
    fun weekdaysSkipTheWeekend() {
        // Friday 2026-12-18 -> Monday 2026-12-21.
        assertEquals(ms("2026-12-21T09:00:00"), Reminders.nextTrigger(ms("2026-12-18T09:00:00"), "weekdays", ms("2026-12-18T09:00:05"), zone))
    }

    @Test
    fun keepsWallClockTimeAcrossDaylightSaving() {
        // Israel moves its clocks on 2027-03-26; 07:30 stays 07:30 local.
        val next = Reminders.nextTrigger(ms("2027-03-25T07:30:00"), "daily", ms("2027-03-25T07:30:05"), zone)
        assertNotNull(next)
        assertEquals(ms("2027-03-26T07:30:00"), next)
    }

    @Test
    fun describesAReminderInOneLine() {
        val d = Reminders.describe(Reminder(1, "call mom", ms("2026-12-17T17:00:00"), "daily"), zone)
        assertEquals("call mom, Thu 17 Dec 17:00, every day", d)
    }
}
