package io.pixdroid

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppLogTest {
    @Test
    fun keepsOnlyTheNewestEntries() {
        AppLog.clear()
        repeat(400) { AppLog.add("wake", "event $it") }
        val text = AppLog.text()
        assertTrue(text.contains("event 399"))
        assertTrue(!text.contains("event 5 ") && !text.contains("event 0\n"))
    }
}
