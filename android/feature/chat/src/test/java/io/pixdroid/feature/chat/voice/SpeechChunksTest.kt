package io.pixdroid.feature.chat.voice

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpeechChunksTest {
    @Test
    fun longTextIsCutAtSentencesWithoutLosingAnything() {
        val text = "One sentence here. Another one follows. ".repeat(20)
        val chunks = speechChunks(text, 100)
        assertTrue(chunks.all { it.length <= 100 })
        assertEquals(text, chunks.joinToString(""))
        assertEquals(listOf("short"), speechChunks("short", 100))
    }
}
