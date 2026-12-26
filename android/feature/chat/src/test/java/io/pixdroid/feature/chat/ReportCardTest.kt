package io.pixdroid.feature.chat

import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.core.domain.model.MessageStatus
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReportCardTest {
    @Test
    fun `reports count the calendar card instead of pasting it`() {
        val answer = ChatMessage("a", "You have 1 event:\n\n<pixcal>[{\"t\":\"x\",\"s\":\"2026-12-28T09:00:00\"}]</pixcal>", MessageSender.AGENT, timestamp = 2, status = MessageStatus.SENT)
        val ask = ChatMessage("q", "next week?", MessageSender.USER, timestamp = 1, status = MessageStatus.SENT)
        val messages = listOf(answer, ask)
        for (text in listOf(HandOff.buildText("stuck", messages), HandOff.buildFeedbackText("Other", "", answer, messages))) {
            assertFalse("<pixcal>" in text)
            assertTrue("[calendar card: 1 events]" in text)
        }
    }
}
