package io.pixdroid.widget

/** One displayed line of the daily report. */
data class ReportLine(val text: String, val heading: Boolean)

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
        if (t.isNotBlank()) out += ReportLine(t.trim(), heading)
    }
    return out
}
