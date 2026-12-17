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

    @Test
    fun `an all-day event of yesterday does not leak into tomorrow's range`() {
        // Thursday 17 Dec all-day = 17 00:00Z to 18 00:00Z. A range starting Friday 18 Dec 00:00 Israel (17 22:00Z) must not include it.
        val begin = AllDayTime.utcMidnightOfLocalDate(local("2026-12-17T00:00:00"), israel)
        val end = begin + 24 * 3600_000L
        val fri = local("2026-12-18T00:00:00")
        val nextThu = local("2026-12-25T00:00:00")
        assertEquals(false, AllDayTime.overlapsLocalDates(begin, end, fri, nextThu, israel))
        // Friday's own all-day event is inside, and so is Thursday 24th (the last day before the range ends).
        val fb = AllDayTime.utcMidnightOfLocalDate(fri, israel)
        assertEquals(true, AllDayTime.overlapsLocalDates(fb, fb + 24 * 3600_000L, fri, nextThu, israel))
        val tb = AllDayTime.utcMidnightOfLocalDate(local("2026-12-24T00:00:00"), israel)
        assertEquals(true, AllDayTime.overlapsLocalDates(tb, tb + 24 * 3600_000L, fri, nextThu, israel))
        // The 25th starts exactly where the range ends.
        val xb = AllDayTime.utcMidnightOfLocalDate(nextThu, israel)
        assertEquals(false, AllDayTime.overlapsLocalDates(xb, xb + 24 * 3600_000L, fri, nextThu, israel))
    }
}
