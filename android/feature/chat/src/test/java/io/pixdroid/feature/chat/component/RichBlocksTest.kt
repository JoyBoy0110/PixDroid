package io.pixdroid.feature.chat.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RichBlocksTest {
    @Test
    fun splitsTextAndBlocks() {
        val s = parseRichSegments("Here:\n```kotlin\nval a = 1\n```\nDone")
        assertEquals(3, s.size)
        assertEquals(RichSegment.Block("kotlin", "val a = 1"), s[1])
        assertEquals(RichSegment.Text("Done"), s[2])
    }

    @Test
    fun unclosedFenceRunsToEnd() {
        val s = parseRichSegments("x\n```bash\nls -la")
        assertEquals(RichSegment.Block("bash", "ls -la"), s.last())
    }

    @Test
    fun plainTextIsOneSegment() {
        assertEquals(listOf<RichSegment>(RichSegment.Text("hello")), parseRichSegments("hello"))
    }

    @Test
    fun mailDraftParsesHeaders() {
        val m = parseMailDraft("To: a@b.com\nSubject: Hi\n\nHello there\nBye")
        assertEquals(listOf("To" to "a@b.com", "Subject" to "Hi"), m.headers)
        assertEquals("Hello there\nBye", m.body)
    }

    @Test
    fun bodyWithColonIsNotHeader() {
        val m = parseMailDraft("Dear Sam, note: this is the body")
        assertTrue(m.headers.isEmpty())
    }

    @Test
    fun stepsParse() {
        assertEquals(listOf("Open" to "the app", "Tap" to ""), parseStepList("1. Open | the app\n2) Tap"))
    }

    @Test
    fun speechDropsCodeKeepsSteps() {
        val t = speakable("Do this\n```steps\nOpen | the app\nTap Save\n```\n```js\nx()\n```")
        assertTrue(t.contains("the app"))
        assertTrue(!t.contains("x()"))
    }
}
