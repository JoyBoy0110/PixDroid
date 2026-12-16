package io.pixdroid.assistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenTextTest {
    @Test
    fun dropsBlanksAndRepeats() {
        assertEquals("a\nb\na", ScreenText.join(listOf("a", " a ", "", "b", "a")))
    }

    @Test
    fun capsLongPages() {
        val t = ScreenText.join(listOf("x".repeat(9000)))
        assertTrue(t.endsWith("[truncated]") && t.length < 6100)
    }
}
