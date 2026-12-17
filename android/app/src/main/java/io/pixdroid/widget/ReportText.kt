package io.pixdroid.widget

/** One displayed line of the daily report. */
data class ReportLine(val text: String, val heading: Boolean, val hero: Boolean = false, val accent: Int = 0)

/** Card colour of a section, from its title (English words or its emoji): weather blue, today purple, notifications amber, reminders green, music pink. */
fun accentFor(title: String): Int {
    val t = title.lowercase()
    return when {
        "weather" in t || "☀" in t || "🌤" in t || "מזג" in t -> 0xFF3B82F6.toInt()
        "today" in t || "calendar" in t || "📅" in t || "יומן" in t -> 0xFF8B5CF6.toInt()
        "notification" in t || "🔔" in t || "התראות" in t -> 0xFFF59E0B.toInt()
        "reminder" in t || "✅" in t || "תזכור" in t -> 0xFF22C55E.toInt()
        "playing" in t || "music" in t || "🎵" in t -> 0xFFEC4899.toInt()
        else -> 0xFF22D3EE.toInt()
    }
}

/**
 * Turns the model's markdown-ish briefing into plain lines for a widget list:
 * headings and "**Bold:**" lines are marked, bullets become "•", other markup is dropped, blank lines are skipped.
 */
fun reportLines(markdown: String): List<ReportLine> {
    val out = ArrayList<ReportLine>()
    for (raw in markdown.replace("\r", "").lines()) {
        var t = raw.trim()
        if (t.isEmpty() || t.all { it == '-' || it == '_' || it == '*' || it == '=' }) continue
        var heading = false
        if (t.startsWith("#")) { heading = true; t = t.trimStart('#').trim() }
        val bulletMatch = Regex("^([-*+]|\\d+[.)])\\s+").find(t)
        if (bulletMatch != null) t = (if (bulletMatch.groupValues[1][0].isDigit()) bulletMatch.groupValues[1] else "•") + " " + t.substring(bulletMatch.value.length)
        if (Regex("^\\*\\*[^*]+\\*\\*:?$").matches(t)) heading = true
        t = t.replace("**", "").replace("__", "").replace("`", "")
        t = Regex("\\[([^\\]]+)]\\([^)]*\\)").replace(t, "$1")
        if (t.isBlank()) continue
        val seenHeading = out.any { it.heading }
        out += when {
            heading -> ReportLine(t.trim(), true, accent = accentFor(t))
            !seenHeading && out.count { it.hero } < 2 -> ReportLine(t.trim(), false, hero = true) // greeting + the day's main point
            else -> ReportLine(t.trim(), false, accent = out.lastOrNull { it.heading }?.accent ?: 0)
        }
    }
    return out
}
