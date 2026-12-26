package io.pixdroid.feature.chat.voice

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SttRetryTest {
    @Test
    fun aDroppedSpeechServiceIsRetriedOnce() {
        assertTrue(shouldRetryListening(11, retried = false))
        assertFalse(shouldRetryListening(11, retried = true))
        assertFalse(shouldRetryListening(9, retried = false))
    }
}
