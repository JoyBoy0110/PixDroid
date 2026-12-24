package io.pixdroid.wake

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class VoskGateTest {
    private val names = listOf("hey pix")
    private fun w(vararg p: Pair<String, Double>) = p.map { HeardWord(it.first, it.second) }

    @Test
    fun `accepts a clear confident hey pix`() {
        assertEquals("hey pix", voskAccept(w("hey" to 0.95, "pix" to 0.9), names, peakLevel = 6000))
    }

    @Test
    fun `rejects low confidence noise that landed on the name`() {
        assertNull(voskAccept(w("hey" to 0.5, "pix" to 0.4), names, peakLevel = 6000))
    }

    @Test
    fun `rejects the name when the microphone only heard hiss`() {
        assertNull(voskAccept(w("hey" to 0.99, "pix" to 0.99), names, peakLevel = 300))
    }

    @Test
    fun `rejects partial or wrong phrases`() {
        assertNull(voskAccept(w("hey" to 0.99), names, peakLevel = 6000))
        assertNull(voskAccept(w("pix" to 0.99), names, peakLevel = 6000))
        assertNull(voskAccept(w("hey" to 0.99, "pick" to 0.99), names, peakLevel = 6000))
        assertNull(voskAccept(emptyList(), names, peakLevel = 6000))
    }

    @Test
    fun `unknown filler around the name is ignored`() {
        assertEquals("hey pix", voskAccept(w("[unk]" to 0.2, "hey" to 0.9, "pix" to 0.9), names, 5000))
    }

    @Test
    fun `grammar keeps the real names and adds decoys`() {
        val g = voskGrammar(names)
        assertEquals("hey pix", g.first())
        assertEquals("[unk]", g.last())
        assert("hey pick" in g && "hey" in g)
        assertEquals(g.size, g.distinct().size)
    }

    @Test
    fun `a same sounding word wakes, as heard on the phone`() {
        assertEquals("hey pix", voskAccept(w("hey" to 1.0, "peaks" to 1.0), names, peakLevel = 2659))
        assertEquals("hey pix", voskAccept(w("hey" to 0.9, "pics" to 0.9), names, peakLevel = 2659))
        assertNull(voskAccept(w("hey" to 1.0, "peaks" to 0.67), names, peakLevel = 2426))
        assertNull(voskAccept(w("hey" to 1.0, "bix" to 1.0), names, peakLevel = 2659))
    }
}
