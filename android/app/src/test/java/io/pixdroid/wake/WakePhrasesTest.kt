package io.pixdroid.wake

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WakePhrasesTest {
    @Test
    fun prefixIsAddedToEveryName() {
        assertEquals(listOf("hey Pix", "hey פיקס"), WakeWordService.wakePhrases("hey", listOf("Pix", "פיקס")))
        assertEquals(listOf("Pix"), WakeWordService.wakePhrases("  ", listOf("Pix")))
    }
}
