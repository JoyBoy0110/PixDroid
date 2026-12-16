package io.pixdroid.feature.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FeedbackLogTest {
    private fun e(id: String, rating: Int, reason: String = "", time: Long = 1L, q: String = "q", a: String = "a", note: String = "") =
        FeedbackEntry(id, rating, reason, note, q, a, time)

    @Test
    fun `round trip keeps tabs, newlines, unicode and symbols`() {
        val tricky = e("m=1#x", -1, "Wrong\tapp", 5L, "play שיר\nnow", "100% \"done\" ✓", "note\twith tab")
        assertEquals(listOf(tricky), FeedbackLog.parse(FeedbackLog.serialize(listOf(tricky))))
    }

    @Test
    fun `parse skips broken lines`() {
        assertEquals(emptyList<FeedbackEntry>(), FeedbackLog.parse("nope\n1\t2\t3"))
        assertEquals(emptyList<FeedbackEntry>(), FeedbackLog.parse(null))
    }

    @Test
    fun `upsert replaces the same answer and caps the log`() {
        val list = FeedbackLog.upsert(listOf(e("a", 1)), e("a", -1, "Too slow"))
        assertEquals(1, list.size)
        assertEquals(-1, list[0].rating)
        val big = (1..320).map { e("id$it", -1) }.fold(emptyList<FeedbackEntry>()) { acc, x -> FeedbackLog.upsert(acc, x) }
        assertEquals(300, big.size)
        assertEquals("id320", big.last().id)
    }

    @Test
    fun `summary prompt groups bad answers by reason and leaves out good ones by default`() {
        val entries = listOf(
            e("1", -1, "Used the wrong app", 3, "play music", "Opened YouTube Music", "I use Apple Music"),
            e("2", -1, "Used the wrong app", 2),
            e("3", -1, "Too slow", 1),
            e("4", 1, "", 4, "good q", "good a"),
        )
        val p = FeedbackLog.buildSummaryPrompt(entries)
        assertTrue(p.contains("3 answers"))
        assertTrue(p.contains("Used the wrong app (2), Too slow (1)"))
        assertTrue(p.contains("My note: I use Apple Music"))
        assertFalse(p.contains("good q"))
        assertTrue(FeedbackLog.buildSummaryPrompt(entries, includeGood = true).contains("good q"))
    }

    @Test
    fun `summary prompt respects the entry limit with the newest first`() {
        val entries = (1..60).map { e("id$it", -1, "Other", it.toLong(), "question$it") }
        val p = FeedbackLog.buildSummaryPrompt(entries, maxEntries = 5)
        assertTrue(p.contains("question60"))
        assertFalse(p.contains("question10\n"))
    }
}
