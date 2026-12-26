package io.pixdroid.assistant.actions

import java.util.Calendar
import java.util.TimeZone

/**
 * The calendar provider stores an all-day event as midnight UTC of its first day and midnight UTC after its
 * last day, with the event time zone set to UTC. Local midnight (what an app naturally has) lands on the
 * previous day for anyone east of Greenwich: 00:00 on Monday in Israel is 22:00 UTC on Sunday.
 */
object AllDayTime {
    /** The local calendar date of [localMillis], as midnight UTC of the same date. */
    fun utcMidnightOfLocalDate(localMillis: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val local = Calendar.getInstance(zone).apply { timeInMillis = localMillis }
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        }.timeInMillis
    }

    /** Start and (exclusive) end for an all-day event, at least one day long. */
    fun range(startLocal: Long, endLocal: Long?, zone: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
        val start = utcMidnightOfLocalDate(startLocal, zone)
        var end = endLocal?.let { utcMidnightOfLocalDate(it, zone) } ?: (start + DAY)
        if (end <= start) end = start + DAY
        return start to end
    }

    /**
     * Does an all-day event (stored as UTC dates) fall inside a range the user means in local dates?
     * The calendar provider compares raw milliseconds, so for UTC+2 it also returns the all-day event of
     * the day BEFORE the range (it ends at 00:00 UTC, which is after 22:00 UTC, the local start).
     */
    fun overlapsLocalDates(beginUtc: Long, endUtc: Long, rangeStartLocal: Long, rangeEndLocal: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
        val qs = utcMidnightOfLocalDate(rangeStartLocal, zone)
        var qe = utcMidnightOfLocalDate(rangeEndLocal, zone)
        val endIsMidnight = Calendar.getInstance(zone).apply { timeInMillis = rangeEndLocal }
            .let { it.get(Calendar.HOUR_OF_DAY) == 0 && it.get(Calendar.MINUTE) == 0 && it.get(Calendar.SECOND) == 0 }
        if (!endIsMidnight) qe += DAY // the range ends during that day: the day is included
        return beginUtc < qe && endUtc > qs
    }

    private const val DAY = 24 * 3600_000L
}

/** Two holiday calendars list the same day twice. A repeat within one calendar is the user's own, so it stays. */
class HolidayCopies {
    private val seen = HashMap<String, String>()

    fun isCopy(title: String, begin: Long, end: Long, allDay: Boolean, calendarId: String): Boolean =
        allDay && seen.getOrPut("$title|$begin|$end") { calendarId } != calendarId
}
