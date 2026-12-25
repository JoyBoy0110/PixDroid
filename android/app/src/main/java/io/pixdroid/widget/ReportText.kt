package io.pixdroid.widget

/** One displayed line of the daily brief. */
data class ReportLine(val text: String, val heading: Boolean, val hero: Boolean = false, val accent: Int = 0, val columns: List<String> = emptyList())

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

/** The brief as widget rows: greeting, then a titled block per source (weather, schedule, alarm, reminders, notifications, recap). */
fun briefLines(b: io.pixdroid.brief.Brief): List<ReportLine> {
    val out = ArrayList<ReportLine>()
    out += ReportLine(io.pixdroid.brief.greetingFor(b.part), false, hero = true)
    out += ReportLine(io.pixdroid.brief.subtitleFor(b.part), false, hero = true)
    fun block(title: String, items: List<String>) {
        if (items.isEmpty()) return
        val a = accentFor(title)
        out += ReportLine(title, true, accent = a)
        items.forEach { out += ReportLine(it, false, accent = a) }
    }
    if ("weather" in b.cards) b.weather?.let { w ->
        val sky = io.pixdroid.brief.skyFor(w.code, w.day)
        val items = io.pixdroid.brief.weatherWidgetLines(w, b.weatherParts, b.now)
        // The hourly forecast is drawn as a strip of columns instead of a sentence.
        val hours = if ("hourly" in b.weatherParts) w.details.hours48.drop(1).take(6).map {
            "%02d\n%s\n%d°".format(it.time.hour, io.pixdroid.brief.skyFor(it.code, it.day).emoji, it.temp) +
                if ("rain" in b.weatherParts) "\n${it.pop}%" else ""
        } else emptyList()
        block("${sky.emoji} Weather", if (hours.isEmpty()) items else items.filterNot { it.startsWith("Next hours:") })
        if (hours.isNotEmpty()) out.add(out.indexOfLast { it.heading } + 2, ReportLine("", false, accent = accentFor("weather"), columns = hours))
    }
    if ("schedule" in b.cards) if (b.calendarAllowed) {
        block("📅 ${b.scheduleTitle}", if (b.events.isEmpty()) listOf("Nothing planned") else b.events.map { "${it.time}  ${it.title}" })
    } else block("📅 ${b.scheduleTitle}", listOf("Allow calendar access in PixDroid"))
    if ("alarm" in b.cards) b.alarm?.let { (t, d) -> block("⏰ Next alarm", listOf(listOfNotNull(t, d, b.alarmFrom?.app).joinToString(" · "))) }
    if ("reminders" in b.cards) block("✅ Reminders", b.reminders.map { (t, w) -> "$t · $w" })
    if ("notifications" in b.cards && b.notificationCount > 0) block("🔔 Notifications", listOf("${b.notificationCount} in 12 h", b.notifications))
    val recap = if ("recap" in b.cards) b.recap?.let { reportLines(it) }.orEmpty().filter { !it.hero } else emptyList()
    if (recap.isNotEmpty()) {
        out += ReportLine("✨ Recap", true, accent = accentFor("recap"))
        recap.take(8).forEach { out += ReportLine(it.text, false, accent = accentFor("recap")) }
    }
    return out
}
