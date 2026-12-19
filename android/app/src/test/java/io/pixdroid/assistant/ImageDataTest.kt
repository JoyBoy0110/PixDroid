package io.pixdroid.assistant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ImageDataTest {
    @Test fun smallPicturesAreNotShrunk() = assertEquals(1, ImageData.sampleSize(1080, 1920))

    @Test fun bigPhotosAreHalvedUntilNearTheLimit() {
        assertEquals(2, ImageData.sampleSize(3000, 4000))
        assertEquals(4, ImageData.sampleSize(6000, 8000))
    }
}
