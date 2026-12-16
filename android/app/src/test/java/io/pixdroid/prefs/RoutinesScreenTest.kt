package io.pixdroid.prefs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RoutinesScreenTest {
    @Test
    fun roundTripsThroughJson() {
        val items = listOf(RoutineItem(" Good night ", "night mode, לילה טוב ,", " set alarm ", "22:30"))
        val back = parseRoutines(routinesToJson(items))
        assertEquals("Good night", back[0].name)
        assertEquals("night mode, לילה טוב", back[0].phrases)
        assertEquals("set alarm", back[0].instructions)
        assertEquals("22:30", back[0].time)
    }
}
