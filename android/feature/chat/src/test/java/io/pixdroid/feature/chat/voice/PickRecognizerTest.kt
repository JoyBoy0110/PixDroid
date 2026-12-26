package io.pixdroid.feature.chat.voice

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PickRecognizerTest {
    private val installed = listOf("io.pixdroid/.Stub", "com.samsung.x/.S", "com.google.tts/.G")

    @Test
    fun `never picks our own empty recognizer`() {
        assertNull(pickRecognizer("io.pixdroid", "com.samsung.x/.S", installed))
        assertEquals("com.google.tts/.G", pickRecognizer("io.pixdroid", "io.pixdroid/.Stub", installed))
        assertEquals("com.google.tts/.G", pickRecognizer("io.pixdroid", null, installed))
    }
}
