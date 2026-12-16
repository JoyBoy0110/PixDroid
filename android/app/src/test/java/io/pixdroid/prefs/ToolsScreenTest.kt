package io.pixdroid.prefs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolsScreenTest {
    @Test
    fun readsEnabledFlagsAndDefaultsToOff() {
        val cfg = Json.parseToJsonElement("""{"tools":{"android":{"calendar":{"enabled":true},"contacts":{"enabled":false}}}}""").jsonObject
        val s = readToolStates(cfg)
        assertTrue(s.getValue("calendar"))
        assertFalse(s.getValue("contacts"))
        assertFalse(s.getValue("communication"))
        assertEquals(TOOL_CATEGORIES.size, s.size)
    }

    @Test
    fun patchTouchesOnlyOneCategory() {
        assertEquals("""{"tools":{"android":{"contacts":{"enabled":true}}}}""", toolPatch("contacts", true).toString())
    }
}
