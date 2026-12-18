package io.pixdroid.feature.chat.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class MessageTimeTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private fun ms(d: Int, h: Int, m: Int) = ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone).toInstant().toEpochMilli()
    private val now = ms(18, 11, 34)

    @Test
    fun labels() {
        assertEquals("09:05", messageTimeLabel(ms(18, 9, 5), now, zone, Locale.ENGLISH))
        assertEquals("Yesterday 23:59", messageTimeLabel(ms(17, 23, 59), now, zone, Locale.ENGLISH))
        assertEquals("Mon 08:00", messageTimeLabel(ms(14, 8, 0), now, zone, Locale.ENGLISH))
        assertEquals("1 Dec 20:15", messageTimeLabel(ms(1, 20, 15), now, zone, Locale.ENGLISH))
        assertEquals("", messageTimeLabel(0, now, zone, Locale.ENGLISH))
    }
}
