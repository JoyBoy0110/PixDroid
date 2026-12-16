package io.pixdroid.feature.chat

import android.content.Context
import androidx.core.content.edit

/** Remembers which answers the user rated (message id -> +1 / -1). Local only, capped. */
object FeedbackStore {
    private const val PREFS = "pix_feedback"
    private const val MAX = 300

    fun parse(raw: String?): LinkedHashMap<String, Int> {
        val out = LinkedHashMap<String, Int>()
        raw.orEmpty().split('\n').forEach { line ->
            val i = line.lastIndexOf('=')
            if (i > 0) line.substring(i + 1).toIntOrNull()?.let { out[line.substring(0, i)] = it }
        }
        return out
    }

    fun serialize(map: Map<String, Int>): String =
        map.entries.toList().takeLast(MAX).joinToString("\n") { "${it.key}=${it.value}" }

    fun load(context: Context): Map<String, Int> =
        try { parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("r", null)) }
        catch (_: Exception) { emptyMap() }

    fun save(context: Context, map: Map<String, Int>) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("r", serialize(map)) }
        } catch (_: Exception) {
        }
    }
}
