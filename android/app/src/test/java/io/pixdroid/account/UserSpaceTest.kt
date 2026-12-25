package io.pixdroid.account

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class UserSpaceTest {
    @TempDir lateinit var dir: File

    private val live get() = File(dir, "live").apply { mkdirs() }
    private fun spaces() = UserSpace(File(dir, "s.json"), listOf(UserSpace.Root(live, { File(dir, "park/$it") }, setOf("vosk"))))
    private fun chats() = File(live, "chats").takeIf { it.exists() }?.readText()

    @Test
    fun `each account keeps its own data through sign out and back`() {
        File(live, "vosk").writeText("model")
        File(live, "chats").writeText("mine")

        assertFalse(spaces().signIn("A@x.com", keep = true))
        assertEquals("a@x.com", spaces().email())

        assertTrue(spaces().signOut())
        assertTrue(spaces().applyPending())
        assertNull(spaces().email())
        assertNull(chats())
        assertEquals("model", File(live, "vosk").readText())

        assertTrue(spaces().canKeep("b@x.com"))
        spaces().signIn("b@x.com", keep = false)
        spaces().applyPending()
        assertNull(chats())
        File(live, "chats").writeText("theirs")

        spaces().signIn("a@x.com", keep = false)
        spaces().applyPending()
        assertEquals("mine", chats())

        spaces().signIn("b@x.com", keep = false)
        spaces().applyPending()
        assertEquals("theirs", chats())
    }

    @Test
    fun `a switch cut off half way finishes on the next start`() {
        File(live, "chats").writeText("mine")
        spaces().signIn("a@x.com", keep = true)
        spaces().signOut()
        // The process died after the data was parked but before the step was saved.
        File(dir, "park/main").mkdirs()
        File(live, "chats").renameTo(File(dir, "park/main/chats"))
        spaces().applyPending()
        spaces().signIn("a@x.com", keep = false)
        spaces().applyPending()
        assertEquals("mine", chats())
    }
}
