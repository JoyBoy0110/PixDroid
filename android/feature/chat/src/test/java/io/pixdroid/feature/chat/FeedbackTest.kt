package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.core.domain.model.MessageStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FeedbackTest {
    private fun m(i: Int, text: String, who: MessageSender) =
        ChatMessage(id = "$i", content = text, sender = who, timestamp = i.toLong(), status = MessageStatus.RECEIVED)

    @Test
    fun `ratings survive a serialize and parse round trip`() {
        val map = linkedMapOf("a-1" to 1, "b=2" to -1)
        assertEquals(map, FeedbackStore.parse(FeedbackStore.serialize(map)))
    }

    @Test
    fun `parse ignores junk and keeps only the newest entries`() {
        assertEquals(emptyMap<String, Int>(), FeedbackStore.parse("garbage\n=1\nx=notanumber"))
        val big = (1..400).associate { "id$it" to 1 }
        assertEquals(300, FeedbackStore.parse(FeedbackStore.serialize(big)).size)
    }

    @Test
    fun `feedback text pairs the rated answer with the question that came before it`() {
        val msgs = listOf(
            m(3, "Opened YouTube Music", MessageSender.AGENT),
            m(2, "play something", MessageSender.USER),
            m(1, "old answer", MessageSender.AGENT),
        )
        val text = HandOff.buildFeedbackText("Used the wrong app", "I use Apple Music", msgs[0], msgs)
        assertTrue(text.contains("Problem: Used the wrong app"))
        assertTrue(text.contains("My note: I use Apple Music"))
        assertTrue(text.contains("What I asked:\nplay something"))
        assertTrue(text.contains("What it answered:\nOpened YouTube Music"))
    }

    @Test
    fun `feedback text carries the debug log only when given`() {
        val msgs = listOf(m(2, "ok", MessageSender.AGENT), m(1, "hi", MessageSender.USER))
        assertTrue(!HandOff.buildFeedbackText("x", "", msgs[0], msgs).contains("Debug log"))
        val withLog = HandOff.buildFeedbackText("x", "", msgs[0], msgs, "TOOL FAILED")
        assertTrue(withLog.contains("Debug log") && withLog.contains("TOOL FAILED"))
    }
}
