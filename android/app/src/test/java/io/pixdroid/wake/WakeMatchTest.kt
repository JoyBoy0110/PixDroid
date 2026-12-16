package io.pixdroid.wake

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WakeMatchTest {
    private val names = listOf("pix", "פיקס", "Hey Cube")

    @Test
    fun `matches exact and embedded names ignoring case and punctuation`() {
        assertEquals("pix", matchName("Pix!", names))
        assertEquals("pix", matchName("ok pix call dad", names))
        assertEquals("Hey Cube", matchName("hey cube", names))
    }

    @Test
    fun `matches hebrew names`() {
        assertEquals("פיקס", matchName("פיקס תתקשר לאבא", names))
    }

    @Test
    fun `tolerates how recognizers spell a name`() {
        val phrases = listOf("hey pix")
        assertEquals("hey pix", matchName("hey picks", phrases))
        assertEquals("hey pix", matchName("Hey Pics call dad", phrases))
        assertEquals("hey pix", matchName("hay pix", phrases))
    }

    @Test
    fun `fuzzy matching still rejects different words`() {
        val phrases = listOf("hey pix")
        assertNull(matchName("hey siri", phrases))
        assertNull(matchName("they play music", phrases))
        assertNull(matchName("pix", phrases))
    }

    @Test
    fun `ignores unrelated or empty speech`() {
        assertNull(matchName("what time is it", names))
        assertNull(matchName("   ", names))
        assertNull(matchName("anything", emptyList()))
    }
}
