package io.pixdroid.widget

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReportTextTest {
    @Test
    fun cleansMarkdownForTheWidget() {
        val lines = reportLines("Good morning!\n\n## Calendar\n- **09:00** Standup\n* Lunch [menu](http://x)\n---\n**Notifications:**\n1. Mom called\n")
        assertEquals(listOf("Good morning!", "Calendar", "• 09:00 Standup", "• Lunch menu", "Notifications:", "1. Mom called"), lines.map { it.text })
        assertTrue(lines[1].heading)
        assertTrue(lines[4].heading)
        assertFalse(lines[2].heading)
    }

    @Test
    fun emptyReportHasNoLines() {
        assertTrue(reportLines("  \n\n").isEmpty())
    }
}
