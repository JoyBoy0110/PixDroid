package io.pixdroid.reminders

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One reminder: what to say, when, and whether it comes back ("none", "daily", "weekly", "weekdays"). */
data class Reminder(val id: Long, val text: String, val at: Long, val repeat: String = "none")

object Reminders {
    private const val PREFS = "pix_reminders"
    private const val KEY = "items"
    private const val KEY_NEXT_ID = "next_id"

    fun all(context: Context): List<Reminder> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Reminder(o.getLong("id"), o.getString("text"), o.getLong("at"), o.optString("repeat", "none"))
            }
        }.getOrDefault(emptyList()).sortedBy { it.at }
    }

    fun get(context: Context, id: Long): Reminder? = all(context).firstOrNull { it.id == id }

    private fun save(context: Context, items: List<Reminder>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("id", it.id).put("text", it.text).put("at", it.at).put("repeat", it.repeat))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, arr.toString()) }
    }

    @Synchronized
    fun add(context: Context, text: String, at: Long, repeat: String): Reminder {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = sp.getLong(KEY_NEXT_ID, 1L)
        sp.edit { putLong(KEY_NEXT_ID, id + 1) }
        val r = Reminder(id, text, at, repeat)
        save(context, all(context) + r)
        return r
    }

    @Synchronized
    fun update(context: Context, r: Reminder) = save(context, all(context).filter { it.id != r.id } + r)

    @Synchronized
    fun remove(context: Context, id: Long) = save(context, all(context).filter { it.id != id })

    /** The reminders whose id equals [idOrMatch], else whose text contains it (any case). */
    fun find(context: Context, idOrMatch: String): List<Reminder> {
        val items = all(context)
        idOrMatch.trim().toLongOrNull()?.let { id -> items.filter { it.id == id }.takeIf { it.isNotEmpty() }?.let { return it } }
        val q = idOrMatch.trim().lowercase()
        return items.filter { it.text.lowercase().contains(q) }
    }

    /**
     * When a repeating reminder next fires after [after], keeping the same wall-clock time across daylight saving.
     * Null for a reminder that does not repeat.
     */
    fun nextTrigger(at: Long, repeat: String, after: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (repeat == "none") return null
        var t = ZonedDateTime.ofInstant(Instant.ofEpochMilli(at), zone)
        val limit = Instant.ofEpochMilli(after)
        // Skip ahead in whole steps; the loop is bounded so a very old reminder cannot spin.
        repeat(5000) {
            t = when (repeat) {
                "weekly" -> t.plusWeeks(1)
                "weekdays" -> {
                    var n = t.plusDays(1)
                    while (n.dayOfWeek.value > 5) n = n.plusDays(1)
                    n
                }
                else -> t.plusDays(1)
            }
            if (t.toInstant().isAfter(limit)) return t.toInstant().toEpochMilli()
        }
        return null
    }

    /** Reads "2026-12-17T17:00:00" (local, zone and seconds optional) into epoch millis. */
    fun parseLocal(text: String, zone: ZoneId = ZoneId.systemDefault()): Long? = runCatching {
        val t = text.trim().removeSuffix("Z").substringBefore('+').let { if (it.length == 16) "$it:00" else it }
        LocalDateTime.parse(t).atZone(zone).toInstant().toEpochMilli()
    }.getOrNull()

    private val whenFormat = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH)

    fun describe(r: Reminder, zone: ZoneId = ZoneId.systemDefault()): String {
        val whenText = ZonedDateTime.ofInstant(Instant.ofEpochMilli(r.at), zone).format(whenFormat)
        val rep = when (r.repeat) { "daily" -> ", every day"; "weekly" -> ", every week"; "weekdays" -> ", weekdays"; else -> "" }
        return "${r.text.take(60)}, $whenText$rep"
    }
}
