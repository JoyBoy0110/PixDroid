package io.pixdroid.feature.chat.screen

import io.pixdroid.core.domain.model.Conversation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ChatsFilterTest {
    private val chats = listOf(
        Conversation("a", "Trip to Eilat", true, 3),
        Conversation("b", "", false, 2),
        Conversation("c", "Work notes", false, 1),
    )

    @Test
    fun `no query keeps every chat in order`() {
        assertEquals(listOf("a", "b", "c"), filterChats(chats, "  ", null, "New chat").map { it.id })
    }

    @Test
    fun `matches titles case-insensitively and the untitled label`() {
        assertEquals(listOf("a"), filterChats(chats, "eilat", null, "New chat").map { it.id })
        assertEquals(listOf("b"), filterChats(chats, "new", null, "New chat").map { it.id })
    }

    @Test
    fun `also matches chats whose messages contain the text`() {
        assertEquals(listOf("c"), filterChats(chats, "zzz", setOf("c"), "New chat").map { it.id })
    }
}
