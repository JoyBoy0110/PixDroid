package io.pixdroid.feature.chat.assistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpeechTextTest {
    @Test
    fun stripsMarkdownBeforeReadingAloud() {
        assertEquals("Hello world and a link", spokenPart("**Hello** _world_ and [a link](https://x.y)"))
        assertEquals("one two", spokenPart("- one\n- two"))
    }

    @Test
    fun cutsLongRepliesAtASentenceEnd() {
        val long = "First sentence is here. " + "Second sentence goes on and on. ".repeat(30)
        val spoken = spokenPart(long, 120)
        assertTrue(spoken.length <= 120, spoken)
        assertTrue(spoken.endsWith("."), spoken)
    }

    @Test
    fun shortRepliesAreUntouched() {
        assertEquals("You have 2 events.", spokenPart("You have 2 events.", 320))
    }

    @Test
    fun calendarCardMarkerIsNotRead() {
        assertEquals("You have 1 event:", spokenPart("You have 1 event:<pixcal>[]</pixcal>", 320))
    }
}
