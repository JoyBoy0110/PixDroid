package io.pixdroid.assistant.actions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class AllDayTimeTest {
    private val israel = TimeZone.getTimeZone("Asia/Jerusalem")
    private fun local(s: String, zone: TimeZone = israel) =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = zone }.parse(s)!!.time
    private fun utcDate(ms: Long) =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(ms)

    @Test
    fun `local midnight in Israel stays on the same calendar date`() {
        // Plain local midnight would be 2026-12-22T22:00Z, i.e. the day before: the bug that showed Sunday.
        assertEquals("2026-12-23T00:00:00", utcDate(AllDayTime.utcMidnightOfLocalDate(local("2026-12-23T00:00:00"), israel)))
    }

    @Test
    fun `west of Greenwich keeps the date too`() {
        val ny = TimeZone.getTimeZone("America/New_York")
        assertEquals("2026-12-23T00:00:00", utcDate(AllDayTime.utcMidnightOfLocalDate(local("2026-12-23T00:00:00", ny), ny)))
    }

    @Test
    fun `two full days run from the first midnight to the midnight after the last`() {
        val (s, e) = AllDayTime.range(local("2026-12-23T00:00:00"), local("2026-12-25T00:00:00"), israel)
        assertEquals("2026-12-23T00:00:00", utcDate(s))
        assertEquals("2026-12-25T00:00:00", utcDate(e))
    }

    @Test
    fun `missing or backwards end gives one day`() {
        val (s, e) = AllDayTime.range(local("2026-12-23T00:00:00"), null, israel)
        assertEquals(24 * 3600_000L, e - s)
        val (s2, e2) = AllDayTime.range(local("2026-12-23T00:00:00"), local("2026-12-22T00:00:00"), israel)
        assertEquals(24 * 3600_000L, e2 - s2)
    }
}
