package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.core.domain.model.MessageStatus
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HandOffTest {
    private fun m(i: Int, text: String, who: MessageSender) =
        ChatMessage(id = "$i", content = text, sender = who, timestamp = i.toLong(), status = MessageStatus.RECEIVED)

    @Test
    fun `text has reason, question and conversation in order`() {
        val text = HandOff.buildText(
            "No answer after 60s",
            listOf(m(2, "It timed out", MessageSender.AGENT), m(1, "add a meeting at 9", MessageSender.USER)),
        )
        assertTrue(text.contains("No answer after 60s"))
        assertTrue(text.contains("What I asked it:\nadd a meeting at 9"))
        assertTrue(text.indexOf("Me: add a meeting at 9") < text.indexOf("PixDroid: It timed out"))
    }

    @Test
    fun `long messages are trimmed and secrets are not requested`() {
        val long = "x".repeat(5000)
        val text = HandOff.buildText("r", listOf(m(1, long, MessageSender.USER)))
        assertTrue(text.length < 2500)
        assertFalse(text.contains("api key", ignoreCase = true))
    }
}
