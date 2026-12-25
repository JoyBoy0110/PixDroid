package io.pixdroid.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class SnapshotTest {
    private fun chat(id: String, title: String = "", at: Long = 1) = Chat(id, title, false, 1, at)
    private fun msg(id: String, chat: String = "c") = Msg(id, chat, "text $id", "USER", 1, "SENT")
    private fun snap(vararg ids: String, memory: String = "") = Snapshot(
        chats = mapOf("c" to chat("c")),
        messages = ids.associateWith { msg(it) },
        files = mapOf("MEMORY.md" to memory),
    )

    @Test
    fun `new messages from both sides are kept and deletions travel`() {
        val base = snap("1", "2")
        val merged = Snapshot.merge(base, snap("1", "2", "3"), snap("2", "4"))
        assertEquals(setOf("2", "3", "4"), merged.messages.keys)
    }

    @Test
    fun `a missing Drive copy never deletes what is here`() {
        assertEquals(setOf("1"), Snapshot.merge(snap("1", "2"), snap("1"), null).messages.keys)
    }

    @Test
    fun `a deleted chat stays deleted unless it was written to elsewhere`() {
        val base = snap("1")
        val gone = Snapshot(files = base.files)
        assertEquals(emptySet<String>(), Snapshot.merge(base, gone, base).chats.keys)
        assertEquals(setOf("c"), Snapshot.merge(base, gone, snap("1", "2")).chats.keys)
    }

    @Test
    fun `memory changed on both sides keeps the lines of both`() {
        val merged = Snapshot.merge(snap(memory = "a"), snap(memory = "a\nmine"), snap(memory = "a\ntheirs"))
        assertEquals("a\nmine\ntheirs", merged.files["MEMORY.md"])
        assertEquals("new", Snapshot.merge(snap(memory = "a"), snap(memory = "a"), snap(memory = "new")).files["MEMORY.md"])
    }

    @Test
    fun `a copy reads back and a newer format is refused`() {
        val s = snap("1", memory = "m").copy(settings = mapOf("call_name" to "N"))
        assertEquals(s, Snapshot.decode(s.encode()))
        assertThrows(IllegalArgumentException::class.java) { Snapshot.decode("""{"v":2}""") }
    }
}
