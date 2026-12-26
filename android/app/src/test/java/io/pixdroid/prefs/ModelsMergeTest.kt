package io.pixdroid.prefs

import androidx.compose.ui.text.AnnotatedString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ModelsMergeTest {
    @Test fun mergeKeepsExistingAndActivatesFirstNew() {
        val old = listOf(ModelItem("Old", "m1", hasKey = true, active = true))
        val m = mergeModels(old, listOf(ModelItem("A", "x", apiKey = "k"), ModelItem("B", "y", apiKey = "k")))
        assertEquals(listOf("Old", "A", "B"), m.map { it.name })
        assertEquals(listOf(false, true, false), m.map { it.active })
    }

    @Test fun sameNameReplaces() {
        val m = mergeModels(listOf(ModelItem("A", "old")), listOf(ModelItem("A", "new", apiKey = "k")))
        assertEquals(listOf("new"), m.map { it.model })
    }

    @Test fun nothingAddedChangesNothing() {
        val old = listOf(ModelItem("Old", "m1", active = true))
        assertEquals(old, mergeModels(old, emptyList()))
    }

    @Test fun uniqueNames() {
        assertEquals("Groq", uniqueName("Groq", emptyList()))
        assertEquals("Groq 2", uniqueName("Groq", listOf("Groq")))
        assertEquals("Groq 3", uniqueName("Groq", listOf("Groq", "Groq 2")))
    }

    @Test fun visionAndOffSurviveASave() {
        val json = modelsToJson(listOf(ModelItem("A", "x", vision = true, disabled = true)), auto = true)
        val (back, _) = parseModels(json)
        assertEquals(true to true, back[0].vision to back[0].disabled)
    }

    @Test fun savedKeyShowsDotsButStaysBlank() {
        val t = SavedKeyDots.filter(AnnotatedString(""))
        assertEquals(12, t.text.length)
        assertEquals(0, t.offsetMapping.transformedToOriginal(12))
        assertEquals("\u2022\u2022", SavedKeyDots.filter(AnnotatedString("ab")).text.text)
    }
}
