package io.pixdroid.feature.chat.component

import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** "11:34" today, "Yesterday 11:34", "Wed 11:34" within the week, else "17 Dec 11:34". Empty for an unknown time. */
fun messageTimeLabel(timestampMs: Long, nowMs: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
    if (timestampMs <= 0L) return ""
    val t = Instant.ofEpochMilli(timestampMs).atZone(zone)
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val clock = "%02d:%02d".format(t.hour, t.minute)
    val days = java.time.temporal.ChronoUnit.DAYS.between(t.toLocalDate(), today)
    return when {
        days == 0L -> clock
        days == 1L -> "Yesterday $clock"
        days in 2..6 -> "${t.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} $clock"
        else -> "${t.dayOfMonth} ${t.month.getDisplayName(TextStyle.SHORT, locale)} $clock"
    }
}
