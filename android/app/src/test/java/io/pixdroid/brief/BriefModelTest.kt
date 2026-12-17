package io.pixdroid.brief

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class BriefModelTest {
    @Test
    fun titleFollowsTheTimeOfDay() {
        assertEquals("Late night recap", greetingFor(partOf(1)))
        assertEquals("Late night recap", greetingFor(partOf(23)))
        assertEquals("Good morning", greetingFor(partOf(8)))
        assertEquals("Good afternoon", greetingFor(partOf(14)))
        assertEquals("Good evening", greetingFor(partOf(19)))
        assertEquals("Time to wrap up the day. Sweet dreams.", subtitleFor(Part.NIGHT))
    }

    @Test
    fun weatherCodes() {
        assertEquals("🌙", skyFor(0, day = false).emoji)
        assertEquals("☀️", skyFor(0, day = true).emoji)
        assertEquals("Mostly sunny tomorrow. High of 18°", outlookFor(1, 18))
        assertEquals("Rain", skyFor(63).text)
    }

    private val sample = """{
      "current":{"temperature_2m":12.6,"weather_code":2,"is_day":0},
      "hourly":{"time":["2026-12-18T00:00","2026-12-18T01:00","2026-12-18T02:00","2026-12-18T03:00","2026-12-18T04:00","2026-12-18T05:00","2026-12-18T06:00","2026-12-18T07:00"],
                "precipitation_probability":[0,1,1,2,2,2,5,8],"weather_code":[2,2,1,1,0,0,1,1]},
      "daily":{"time":["2026-12-18","2026-12-19","2026-12-20"],"weather_code":[1,1,0],
               "temperature_2m_max":[17.6,19.0,19.2],"temperature_2m_min":[9.8,8.0,8.4]}}"""

    @Test
    fun parsesOpenMeteo() {
        val w = parseWeather(sample, "Rishon LeZion", LocalDateTime.of(2026, 12, 18, 0, 43))!!
        assertEquals(13, w.temp)
        assertEquals(false, w.day)
        assertEquals(18, w.hi)
        assertEquals(10, w.lo)
        assertEquals("Mostly sunny tomorrow. High of 19°", w.outlook)
        assertEquals(6, w.hours.size)
        assertEquals("00:00", w.hours.first().label)
        assertEquals(listOf(0, 1, 1, 2, 2, 2), w.hours.map { it.pop })
        assertEquals("Today", w.week.first().label)
        assertEquals(3, w.week.size)
    }

    @Test
    fun hoursStartAtTheCurrentHour() {
        val w = parseWeather(sample, "x", LocalDateTime.of(2026, 12, 18, 3, 20))!!
        assertEquals("03:00", w.hours.first().label)
        assertEquals(5, w.hours.size) // only five hours are left in the data
    }

    @Test
    fun badJsonIsNull() {
        assertNull(parseWeather("{}", "x", LocalDateTime.now()))
        assertNull(parseWeather("nope", "x", LocalDateTime.now()))
    }

    @Test
    fun alarmAndNotificationText() {
        val zone = java.time.ZoneId.of("Asia/Jerusalem")
        val now = java.time.ZonedDateTime.of(2026, 12, 18, 0, 43, 0, 0, zone).toInstant().toEpochMilli()
        val at = java.time.ZonedDateTime.of(2026, 12, 18, 9, 5, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("09:05" to "Today", alarmLabel(at, now, zone))
        assertEquals("09:05" to "Tomorrow", alarmLabel(at + 86_400_000L, now, zone))
        assertEquals("WhatsApp 5 · Gmail 2", notificationSummary(mapOf("Gmail" to 2, "WhatsApp" to 5, "Maps" to 1), 2))
        assertTrue(notificationSummary(emptyMap()).isEmpty())
        assertNotNull(greetingFor(Part.MORNING))
    }
}

class BriefWidgetRowsTest {
    @org.junit.jupiter.api.Test
    fun widgetRowsFollowTheBrief() {
        val w = parseWeather(
            """{"current":{"temperature_2m":12.6,"weather_code":2,"is_day":0},"hourly":{"time":["2026-12-18T00:00"],"precipitation_probability":[1],"weather_code":[2]},
               "daily":{"time":["2026-12-18","2026-12-19"],"weather_code":[1,1],"temperature_2m_max":[17.6,19.0],"temperature_2m_min":[9.8,8.0]}}""",
            "Rishon LeZion", java.time.LocalDateTime.of(2026, 12, 18, 0, 43)
        )
        val b = Brief(
            java.time.LocalDateTime.of(2026, 12, 18, 0, 43), Part.NIGHT, w, null, "Today",
            listOf(BriefEvent("17:30", "Movie", false)), true, "09:05" to "Today", listOf("Call mom" to "Today 17:00"), "WhatsApp 5", 5,
            "Good morning!\n## ☀️ Weather\n- sunny", 0L,
        )
        val lines = io.pixdroid.widget.briefLines(b)
        org.junit.jupiter.api.Assertions.assertEquals("Late night recap", lines[0].text)
        org.junit.jupiter.api.Assertions.assertTrue(lines[0].hero && lines[1].hero)
        val heads = lines.filter { it.heading }.map { it.text }
        org.junit.jupiter.api.Assertions.assertEquals(listOf("⛅ Weather", "📅 Today", "⏰ Next alarm", "✅ Reminders", "🔔 Notifications", "✨ Recap"), heads)
        org.junit.jupiter.api.Assertions.assertTrue(lines.any { it.text == "17:30  Movie" })
    }
}
