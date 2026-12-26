package io.pixdroid.feature.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReportCheckTest {
    private val log = """
        09:40:38.746 turn    chat=ws:1 user="delete them"
        09:40:38.747 offer   iter=1 model=openai/big msgs=8
        09:40:38.910 model   Groq failed (413); trying Gemini
        09:40:40.210 tool    android map[action:delete_event event_id:702] -> error=false 18ms "Deleted 1 event(s)"
        09:40:41.185 tool    android map[action:delete_event event_id:694] -> error=false 19ms "Deleted 1 event(s)"
        09:40:41.407 model   Groq failed (413); trying Gemini
        09:42:14.048 tool    android map[action:create_event title:x] -> error=false 21ms "Event created: x (ID: 711)"
        App events:
        09:43:00.000 wake    ignored: hey:0.57 level=1
    """.trimIndent()

    @Test
    fun `lists repeated failures once and flags lost events`() {
        assertEquals(listOf("09:40:38 model: Groq failed (413); trying Gemini (x2)"), ReportCheck.problems(log))
        val change = ReportCheck.changes(log).single()
        assertTrue(change.contains("delete_event x2 (ID 702 694)"), change)
        assertTrue(change.contains("1 more removed than created"), change)
        assertEquals(listOf("openai/big", "Gemini"), ReportCheck.models(log))
    }

    @Test
    fun `app events from before the last update are not problems`() {
        val dated = """
            09:00:00.000 error   backend broke
            App events:
            08:00:00.000 mail    old undated failed
            12-24 10:00:00.000 mail    old failed
            12-25 09:00:00.000 reminder re-arming reminders after android.intent.action.MY_PACKAGE_REPLACED
            12-25 09:05:00.000 wake    listener failed
        """.trimIndent()
        assertEquals(
            listOf("09:00:00 error: backend broke", "12-25 09:05:00 wake: listener failed"),
            ReportCheck.problems(dated),
        )
    }

    @Test
    fun `trim keeps crashes and whole turns and drops wake noise`() {
        val old = "09:00:00.000 turn    user=\"old\"\n" + "09:00:01.000 reply   x\n".repeat(200)
        val text = ReportCheck.trim("=== APP CRASHES ===\nboom\n=== END CRASHES ===\n$old$log", 2000)
        assertTrue(text.contains("boom") && text.contains("turn    chat=ws:1"))
        assertTrue(!text.contains("user=\"old\"") && !text.contains("ignored:"))
        assertTrue(text.contains("1 wake-word lines left out"))
    }

    @Test
    fun latestRequestsComeFromTheTurnLines() {
        val log = "21:28:47.507 turn    chat=ws:a mode=text user=\"reminder of the 2 minutes saying walking\""
        assertEquals(listOf("21:28:47 \"reminder of the 2 minutes saying walking\""), ReportCheck.requests(log))
    }
}
