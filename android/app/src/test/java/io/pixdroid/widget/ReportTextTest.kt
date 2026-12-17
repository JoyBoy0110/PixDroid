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

    @Test
    fun nowBriefLayoutHasGreetingAndColouredCards() {
        val lines = reportLines("Good morning, Naor!\nBusy day: 3 events.\n\n## ☀️ Weather\n- 18° and sunny\n## 📅 Today\n- 09:00 Standup\n## 🔔 Notifications\n- 2 from Mom")
        assertTrue(lines.take(2).all { it.hero })
        assertTrue(lines.drop(2).none { it.hero })
        assertEquals(accentFor("☀️ Weather"), lines[3].accent) // item takes its card's colour
        assertTrue(accentFor("📅 Today") != accentFor("🔔 Notifications"))
        assertEquals(accentFor("☀️ Weather"), lines[2].accent)
    }
}
