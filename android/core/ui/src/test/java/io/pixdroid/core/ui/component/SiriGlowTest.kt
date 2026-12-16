package io.pixdroid.core.ui.component

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SiriGlowTest {
    @Test
    fun blobsStayOnScreenAndMove() {
        var moved = false
        for (i in 0..3) for (k in 0..20) {
            val t = k / 20f
            val (x, y) = blobPosition(i, t, 1f)
            assertTrue(x in 0f..1f && y in 0f..1f)
            if (blobPosition(i, 0f, 0.5f) != blobPosition(i, t, 0.5f)) moved = true
        }
        assertTrue(moved)
    }
}
