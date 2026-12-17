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

    private const val DAY = 24 * 3600_000L
}
