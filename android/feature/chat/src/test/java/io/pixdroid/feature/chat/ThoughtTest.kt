package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.core.domain.model.MessageStatus
import io.pixdroid.feature.chat.component.isGenericThinking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThoughtTest {
    @Test
    fun plainThinkingIsGenericButToolLabelsAreNot() {
        assertTrue(isGenericThinking(null))
        assertTrue(isGenericThinking("Thinking..."))
        assertTrue(isGenericThinking("思考中..."))
        assertFalse(isGenericThinking("Searching... (weather)"))
    }

    @Test
    fun reportCarriesTheThoughtProcess() {
        val answer = ChatMessage(
            id = "a", content = "No events", sender = MessageSender.AGENT, timestamp = 2, status = MessageStatus.RECEIVED,
            thoughts = listOf("Reading your request", "Checking calendar: done (1.2 s)"), thinkingMs = 3400,
        )
        val ask = ChatMessage(id = "q", content = "what is on today", sender = MessageSender.USER, timestamp = 1, status = MessageStatus.SENT)
        val text = HandOff.buildFeedbackText("Wrong", "", answer, listOf(answer, ask))
        assertTrue(text.contains("Thought process"))
        assertTrue(text.contains("2. Checking calendar: done (1.2 s)"))
        assertTrue(text.contains("3.4 s total"))
    }
}
