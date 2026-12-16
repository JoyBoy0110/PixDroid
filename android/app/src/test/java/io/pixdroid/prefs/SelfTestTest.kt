package io.pixdroid.prefs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SelfTestTest {
    private fun models(json: String) = SelfTest.parseModels(Json.parseToJsonElement(json).jsonObject).associateBy { it.name }

    @Test
    fun flagsASavedModelTheBackendCannotUse() {
        // The 3.6.5 bug: the screen listed two models but the backend only had one.
        val c = models("""{"profiles":[{"name":"Groq"},{"name":"Gemini"}],"auto_swap":true,"usable":1,"skipped":["Gemini: cannot determine provider"]}""")
        assertFalse(c.getValue("models_usable").ok)
        assertTrue(c.getValue("models_usable").detail.contains("cannot determine provider"))
        assertFalse(c.getValue("auto_swap").ok)
    }

    @Test
    fun twoUsableModelsWithAutoSwapIsHealthy() {
        val c = models("""{"profiles":[{"name":"A"},{"name":"B"}],"auto_swap":true,"usable":2}""")
        assertTrue(c.values.all { it.ok })
    }

    @Test
    fun formatCountsFailures() {
        val text = SelfTest.format(listOf(Check("a", true, "fine"), Check("b", false, "broken", "do this")))
        assertTrue(text.startsWith("PixDroid self-test: 1 ok, 1 need attention"))
        assertTrue(text.contains("fix: do this"))
        assertEquals(1, Regex("\\[FAIL]").findAll(text).count())
    }
}
