package io.pixdroid.feature.chat

import android.content.Context
import androidx.core.content.edit
import java.net.URLDecoder
import java.net.URLEncoder

/** One rated answer, kept on the phone so the ratings can be reviewed and summarised later. */
data class FeedbackEntry(
    val id: String,
    val rating: Int,
    val reason: String,
    val note: String,
    val question: String,
    val answer: String,
    val time: Long
)

object FeedbackLog {
    private const val PREFS = "pix_feedback"
    private const val KEY = "log"
    private const val MAX_ENTRIES = 300
    private const val MAX_TEXT = 1500

    private fun enc(s: String) = URLEncoder.encode(s.take(MAX_TEXT), "UTF-8")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")

    fun serialize(entries: List<FeedbackEntry>): String = entries.takeLast(MAX_ENTRIES).joinToString("\n") {
        listOf(enc(it.id), it.rating.toString(), enc(it.reason), enc(it.note), enc(it.question), enc(it.answer), it.time.toString())
            .joinToString("\t")
    }

    fun parse(raw: String?): List<FeedbackEntry> = raw.orEmpty().split('\n').mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 7) return@mapNotNull null
        try {
            FeedbackEntry(dec(p[0]), p[1].toInt(), dec(p[2]), dec(p[3]), dec(p[4]), dec(p[5]), p[6].toLong())
        } catch (_: Exception) {
            null
        }
    }

    /** Adds or replaces the entry for the same answer. */
    fun upsert(entries: List<FeedbackEntry>, entry: FeedbackEntry): List<FeedbackEntry> =
        (entries.filterNot { it.id == entry.id } + entry).takeLast(MAX_ENTRIES)

    fun load(context: Context): List<FeedbackEntry> =
        try { parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)) }
        catch (_: Exception) { emptyList() }

    private fun save(context: Context, entries: List<FeedbackEntry>) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, serialize(entries)) }
        } catch (_: Exception) {
        }
    }

    fun record(context: Context, entry: FeedbackEntry) = save(context, upsert(load(context), entry))

    fun remove(context: Context, id: String) = save(context, load(context).filterNot { it.id == id })

    fun clear(context: Context) = save(context, emptyList())

    /**
     * One prompt that asks Claude to summarise every bad rating (and optionally the good ones)
     * into recurring problems and concrete fixes for PixDroid.
     */
    fun buildSummaryPrompt(entries: List<FeedbackEntry>, includeGood: Boolean = false, maxEntries: Int = 40): String {
        val bad = entries.filter { it.rating < 0 }.sortedByDescending { it.time }.take(maxEntries)
        val good = if (includeGood) entries.filter { it.rating > 0 }.sortedByDescending { it.time }.take(10) else emptyList()
        val byReason = bad.groupingBy { it.reason.ifBlank { "Not specified" } }.eachCount().entries.sortedByDescending { it.value }
        return buildString {
            appendLine("Below are ${bad.size} answers from my phone assistant (PixDroid) that I rated as bad${if (good.isNotEmpty()) ", plus ${good.size} I rated as good" else ""}.")
            appendLine("Please summarise the recurring problems, rank them by how often they happen, and give me a concrete list of fixes (prompt changes, tool or code changes) for the PixDroid project.")
            if (byReason.isNotEmpty()) {
                appendLine()
                appendLine("Problems by type: " + byReason.joinToString(", ") { "${it.key} (${it.value})" })
            }
            bad.forEachIndexed { i, e ->
                appendLine()
                appendLine("### Bad answer ${i + 1} — ${e.reason.ifBlank { "Not specified" }}")
                appendLine("I asked: ${e.question.take(400)}")
                appendLine("It answered: ${e.answer.take(600)}")
                if (e.note.isNotBlank()) appendLine("My note: ${e.note.take(400)}")
            }
            good.forEachIndexed { i, e ->
                appendLine()
                appendLine("### Good answer ${i + 1}")
                appendLine("I asked: ${e.question.take(300)}")
                appendLine("It answered: ${e.answer.take(300)}")
            }
            appendLine()
            appendLine(ReportCheck.FIXER_ASK)
        }.trim()
    }
}
