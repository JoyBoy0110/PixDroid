package io.pixdroid.feature.chat.assistant

import io.pixdroid.feature.chat.component.speakable

private val link = Regex("""\[([^\]]+)]\([^)]*\)""")
private val marks = Regex("""[*_`#>|]+""")
private val bullet = Regex("""^\s*[-•]\s+""", RegexOption.MULTILINE)
private val blanks = Regex("""\s+""")

/**
 * What to read aloud from a reply: plain words, no markdown, and at most [maxChars] characters cut at the end
 * of a sentence. The panel always shows the whole reply; only the reading is short.
 */
fun spokenPart(raw: String, maxChars: Int = Int.MAX_VALUE): String {
    val plain = speakable(raw)
        .replace(link, "$1")
        .replace(bullet, "")
        .replace(marks, "")
        .replace(blanks, " ")
        .trim()
    if (plain.length <= maxChars) return plain
    val head = plain.take(maxChars)
    val end = head.indexOfLast { it == '.' || it == '!' || it == '?' || it == '。' }
    return if (end >= maxChars / 3) head.take(end + 1) else head.substringBeforeLast(' ', head).trimEnd() + "…"
}
