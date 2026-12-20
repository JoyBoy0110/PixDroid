package io.pixdroid.prefs

import android.content.Context
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/** What changed in one version: its bullet lines. */
data class ChangelogEntry(val version: String, val notes: List<String>)

/** The changelog: the copy shipped inside the app (every version up to this install) plus the GitHub release notes (newer versions). */
object Changelog {
    private const val RELEASES = "https://api.github.com/repos/JoyBoy0110/PixDroid/releases?per_page=100"

    /** Reads the README-style text: "### x.y.z" headings followed by "- " bullets. Newest first. */
    fun parse(markdown: String): List<ChangelogEntry> {
        val map = LinkedHashMap<String, MutableList<String>>()
        var cur: MutableList<String>? = null
        for (raw in markdown.lines()) {
            val line = raw.trimEnd()
            if (line.startsWith("### ")) {
                cur = map.getOrPut(line.removePrefix("### ").trim()) { mutableListOf() }
            } else if (line.startsWith("- ")) {
                cur?.add(line.removePrefix("- ").trim())
            } else if (line.isNotBlank() && cur != null && cur.isNotEmpty() && (raw.startsWith(" ") || raw.startsWith("\t"))) {
                cur[cur.size - 1] = cur.last() + " " + line.trim()
            }
        }
        return sorted(map.map { ChangelogEntry(it.key, it.value) })
    }

    /** GitHub releases (JSON array): the tag is the version, the body holds the same bullets. */
    fun parseReleases(json: String): List<ChangelogEntry> {
        val arr = runCatching { Json.parseToJsonElement(json).jsonArray }.getOrNull() ?: return emptyList()
        return sorted(arr.mapNotNull {
            val o = it.jsonObject
            val tag = o["tag_name"]?.jsonPrimitive?.content?.removePrefix("v") ?: return@mapNotNull null
            val body = o["body"]?.jsonPrimitive?.content.orEmpty()
            ChangelogEntry(tag, parse("### $tag\n$body").firstOrNull()?.notes.orEmpty())
        })
    }

    /** Merges lists; for a version both know, the one that has notes wins. Newest first. */
    fun merge(vararg lists: List<ChangelogEntry>): List<ChangelogEntry> {
        val map = LinkedHashMap<String, ChangelogEntry>()
        for (l in lists) for (e in l) {
            val old = map[e.version]
            if (old == null || (old.notes.isEmpty() && e.notes.isNotEmpty())) map[e.version] = e
        }
        return sorted(map.values.toList())
    }

    /** Versions after [current] up to and including [latest]. */
    fun between(entries: List<ChangelogEntry>, current: String, latest: String): List<ChangelogEntry> =
        entries.filter { Updater.isNewer(current, it.version) && !Updater.isNewer(latest, it.version) }

    private fun sorted(l: List<ChangelogEntry>) =
        l.sortedWith { a, b -> if (a.version == b.version) 0 else if (Updater.isNewer(a.version, b.version)) 1 else -1 }

    fun bundled(context: Context): List<ChangelogEntry> =
        runCatching { parse(context.assets.open("changelog.md").bufferedReader().readText()) }.getOrDefault(emptyList())

    /** Release notes from GitHub; empty when offline. */
    suspend fun online(): List<ChangelogEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val c = URL(RELEASES).openConnection() as HttpURLConnection
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.connectTimeout = 10_000; c.readTimeout = 15_000
            try {
                if (c.responseCode != 200) emptyList() else parseReleases(c.inputStream.bufferedReader().readText())
            } finally { c.disconnect() }
        }.getOrDefault(emptyList())
    }

    /** "**bold**" becomes bold text; nothing else of markdown is needed here. */
    fun styled(text: String): AnnotatedString = buildAnnotatedString {
        val parts = text.split("**")
        parts.forEachIndexed { i, p ->
            if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p) } else append(p)
        }
    }
}
