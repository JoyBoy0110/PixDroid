package io.pixdroid.brief

import io.pixdroid.core.data.local.entity.MessageEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LatestBriefTest {
    private fun m(id: String, sender: String, content: String) = MessageEntity(
        id = id, conversationId = "daily-review", content = content, sender = sender, imagePathList = null, timestamp = 0, status = "SENT",
    )

    @Test
    fun `an answer to a question is not the brief`() {
        val chat = listOf(
            m("a", "AGENT", "You have 7 events:\n\n<pixcal>[]</pixcal>"), m("q", "USER", "what I have next week"),
            m("b", "AGENT", "Good morning.\n\n## 📅 Today\n- Nothing"),
        )
        assertEquals("b", latestBrief(chat)?.id)
        assertEquals("s", latestBrief(listOf(m("s", "AGENT", "A custom brief")))?.id)
    }
}
