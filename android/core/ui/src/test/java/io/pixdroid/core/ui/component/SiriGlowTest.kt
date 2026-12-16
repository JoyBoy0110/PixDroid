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

    @Test
    fun loopIsSeamless() {
        // The animation restarts at t = 1; the picture must be the same as at t = 0.
        for (i in 0..3) for (level in listOf(0f, 0.5f, 1f)) {
            val (x0, y0) = blobPosition(i, 0f, level)
            val (x1, y1) = blobPosition(i, 1f, level)
            assertTrue(kotlin.math.abs(x0 - x1) < 1e-3f && kotlin.math.abs(y0 - y1) < 1e-3f, "blob $i jumps at the loop point")
        }
    }
}
