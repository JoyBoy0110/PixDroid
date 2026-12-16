package io.pixdroid.assistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MailFilterTest {
    @Test
    fun onlyMailAppsWithEventWords() {
        assertTrue(MailFilter.isCandidate("com.google.android.gm", "Your tickets", "Booking confirmed for Saturday 20:00"))
        assertFalse(MailFilter.isCandidate("com.whatsapp", "Your tickets", "Booking confirmed for Saturday 20:00"))
        assertFalse(MailFilter.isCandidate("com.google.android.gm", "Sale", "50% off everything this week only"))
        assertTrue(MailFilter.isCandidate("com.google.android.gm", "אישור הזמנה", "הכרטיסים שלך להצגה ביום שבת"))
    }

    @Test
    fun parsesLocalTimes() {
        assertTrue(MailFilter.parseLocal("2026-12-20T20:00")!! > 0)
        assertNull(MailFilter.parseLocal("tomorrow"))
        assertNull(MailFilter.parseLocal(""))
        assertEquals(MailFilter.parseLocal("2026-12-20T20:00"), MailFilter.parseLocal("2026-12-20T20:00:30"))
    }
}
