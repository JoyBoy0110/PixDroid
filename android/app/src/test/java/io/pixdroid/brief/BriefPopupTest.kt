package io.pixdroid.brief

import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BriefPopupTest {
    private val at9 = LocalDateTime.of(2026, 12, 18, 9, 0)

    @Test fun showsOnceAfterTheChosenHour() {
        assertTrue(popupDue(true, "08:00", "", at9))
        assertFalse(popupDue(true, "08:00", "2026-12-18", at9))
        assertTrue(popupDue(true, "08:00", "2026-12-17", at9))
    }

    @Test fun notBeforeTheHourOrWhenOff() {
        assertFalse(popupDue(true, "10:00", "", at9))
        assertFalse(popupDue(false, "08:00", "", at9))
    }
}
