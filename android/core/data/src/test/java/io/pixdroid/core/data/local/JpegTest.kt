package io.pixdroid.core.data.local

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class JpegTest {
    @Test
    fun onlyBigPicturesAreShrunk() {
        assertEquals(1080 to 1600, Jpeg.fit(1080, 1600))
        assertEquals(1600 to 1200, Jpeg.fit(4000, 3000))
        assertEquals(738 to 1600, Jpeg.fit(1440, 3120))
    }
}
