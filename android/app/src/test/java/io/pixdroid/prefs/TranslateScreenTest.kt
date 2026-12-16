package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TranslateScreenTest {
    @Test
    fun firstHeardSkipsBlanks() {
        assertEquals("שלום", firstHeard(listOf("", "  שלום ", "x")))
        assertNull(firstHeard(null))
        assertNull(firstHeard(listOf(" ")))
    }

    @Test
    fun hebrewAndEnglishAreOffered() {
        val names = TRANSLATE_LANGUAGES.map { it.name }
        assertTrue("Hebrew" in names && "English" in names)
        assertEquals(names.size, names.toSet().size)
    }
}
