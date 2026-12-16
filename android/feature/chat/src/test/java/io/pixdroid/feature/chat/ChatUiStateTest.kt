package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.feature.chat.voice.VoiceModeState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatUiStateTest {

    @Test
    fun `default state has empty messages`() {
        val state = ChatUiState()

        assertTrue(state.messages.isEmpty())
    }

    @Test
    fun `default state has DISCONNECTED connection`() {
        val state = ChatUiState()

        assertEquals(ConnectionState.DISCONNECTED, state.connectionState)
    }

    @Test
    fun `default state has empty inputText`() {
        val state = ChatUiState()

        assertEquals("", state.inputText)
    }

    @Test
    fun `default state has empty pendingImages`() {
        val state = ChatUiState()

        assertTrue(state.pendingImages.isEmpty())
    }

    @Test
    fun `default state has no error`() {
        val state = ChatUiState()

        assertNull(state.error)
    }

    @Test
    fun `default state has no statusLabel`() {
        val state = ChatUiState()

        assertNull(state.statusLabel)
    }

    @Test
    fun `default state has default voiceModeState`() {
        val state = ChatUiState()

        assertEquals(VoiceModeState(), state.voiceModeState)
    }

    @Test
    fun `default isLoadingMore is false`() {
        val state = ChatUiState()

        assertEquals(false, state.isLoadingMore)
    }

    @Test
    fun `default canLoadMore is true`() {
        val state = ChatUiState()

        assertEquals(true, state.canLoadMore)
    }

    private fun msg(id: String, text: String, sender: io.pixdroid.core.domain.model.MessageSender) =
        io.pixdroid.core.domain.model.ChatMessage(
            id = id, content = text, sender = sender, timestamp = 1L,
            status = io.pixdroid.core.domain.model.MessageStatus.RECEIVED
        )

    @Test
    fun `not stuck while the wait is short`() {
        assertNull(ChatUiState(waitingMs = 10_000).stuckReason)
    }

    @Test
    fun `stuck after the wait passes the limit`() {
        val reason = ChatUiState(waitingMs = ChatUiState.STUCK_AFTER_MS + 1000).stuckReason
        assertTrue(reason!!.startsWith("No answer after"))
    }

    @Test
    fun `stuck when the agent answers with an error right after the user`() {
        val s = ChatUiState(
            messages = listOf(
                msg("2", "Sorry, the request failed: timed out", io.pixdroid.core.domain.model.MessageSender.AGENT),
                msg("1", "what do I have today", io.pixdroid.core.domain.model.MessageSender.USER),
            )
        )
        assertTrue(s.stuckReason != null)
    }

    @Test
    fun `a normal answer is not stuck`() {
        val s = ChatUiState(
            messages = listOf(
                msg("2", "You have a stand-up at 9:15.", io.pixdroid.core.domain.model.MessageSender.AGENT),
                msg("1", "what do I have today", io.pixdroid.core.domain.model.MessageSender.USER),
            )
        )
        assertNull(s.stuckReason)
    }

    @Test
    fun `failure detection covers hebrew`() {
        assertTrue(ChatUiState.looksLikeFailure("יש שגיאה בבקשה"))
    }
}
