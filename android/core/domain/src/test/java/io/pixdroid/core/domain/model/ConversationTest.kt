package io.pixdroid.core.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ConversationTest {
    @Test
    fun `title comes from the first message with whitespace collapsed`() {
        assertEquals("add a meeting today", Conversation.titleFrom("  add a   meeting\n today "))
    }

    @Test
    fun `long titles are cut`() {
        assertEquals(Conversation.MAX_TITLE, Conversation.titleFrom("x".repeat(200)).length)
    }

    @Test
    fun `blank text gives an empty title`() {
        assertEquals("", Conversation.titleFrom("   "))
    }
}
