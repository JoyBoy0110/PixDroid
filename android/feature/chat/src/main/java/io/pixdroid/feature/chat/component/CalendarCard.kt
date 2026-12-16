package io.pixdroid.feature.chat.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pixdroid.core.ui.theme.AccentPink
import io.pixdroid.core.ui.theme.ConnectedGreen
import io.pixdroid.core.ui.theme.DisconnectedRed
import io.pixdroid.core.ui.theme.ElectricPurple
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.OnAccent
import io.pixdroid.core.ui.theme.ReconnectingYellow
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** One event of a calendar lookup, as the backend attaches it to the reply. */
data class CardEvent(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val location: String,
)

private const val OPEN = "<pixcal>"
private const val CLOSE = "</pixcal>"

/**
 * Splits a reply into its text and the calendar events the backend attached after it.
 * Anything unreadable is ignored, and the text is always returned without the marker, so it is
 * also what gets copied, rated and spoken.
 */
fun splitCalendarCard(content: String): Pair<String, List<CardEvent>> {
    val a = content.lastIndexOf(OPEN)
    if (a < 0) return content to emptyList()
    val b = content.indexOf(CLOSE, a)
    val text = content.substring(0, a).trimEnd()
    if (b < 0) return text to emptyList()
    val events = runCatching { parseCardEvents(Json.parseToJsonElement(content.substring(a + OPEN.length, b)).jsonArray) }
        .getOrDefault(emptyList())
    return text to events
}

/** Text of a reply without the calendar marker (for speech, copy and feedback). */
fun stripCalendarCard(content: String): String = splitCalendarCard(content).first

internal fun parseCardEvents(arr: JsonArray): List<CardEvent> = arr.mapNotNull { e ->
    runCatching {
        val o = e.jsonObject
        val start = LocalDateTime.parse(o["s"]!!.jsonPrimitive.content)
        var end = o["e"]?.jsonPrimitive?.contentOrNull?.let { LocalDateTime.parse(it) } ?: start.plusMinutes(30)
        if (!end.isAfter(start)) end = start.plusMinutes(30)
        CardEvent(
            title = o["t"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "(no title)" },
            start = start,
            end = end,
            allDay = o["ad"]?.jsonPrimitive?.booleanOrNull == true,
            location = o["l"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }.getOrNull()
}

/** An event placed on a day's timeline: [lane] of [lanes] side by side columns, minutes from midnight. */
internal data class Placed(val event: CardEvent, val fromMin: Int, val toMin: Int, val lane: Int, val lanes: Int)

/** The events of [day] (all-day ones excluded): clipped to the day, with overlapping ones put in separate lanes. */
internal fun placeOnDay(events: List<CardEvent>, day: LocalDate): List<Placed> {
    val items = events.filter { !it.allDay && it.start.toLocalDate() <= day && it.end.toLocalDate() >= day }
        .map {
            val from = if (it.start.toLocalDate() < day) 0 else it.start.hour * 60 + it.start.minute
            val to = if (it.end.toLocalDate() > day) 24 * 60 else (it.end.hour * 60 + it.end.minute).coerceAtLeast(from + 20)
            Triple(it, from, to.coerceAtMost(24 * 60))
        }
        .sortedWith(compareBy({ it.second }, { it.third }))
    // Group into clusters of mutually overlapping events; each cluster shares its lanes.
    val out = mutableListOf<Placed>()
    var cluster = mutableListOf<Triple<CardEvent, Int, Int>>()
    var clusterEnd = -1
    fun flush() {
        if (cluster.isEmpty()) return
        val laneEnds = mutableListOf<Int>()
        val lanes = IntArray(cluster.size)
        cluster.forEachIndexed { i, t ->
            var lane = laneEnds.indexOfFirst { it <= t.second }
            if (lane < 0) { laneEnds.add(t.third); lane = laneEnds.lastIndex } else laneEnds[lane] = t.third
            lanes[i] = lane
        }
        cluster.forEachIndexed { i, t -> out.add(Placed(t.first, t.second, t.third, lanes[i], laneEnds.size)) }
        cluster = mutableListOf()
    }
    for (t in items) {
        if (cluster.isNotEmpty() && t.second >= clusterEnd) { flush(); clusterEnd = -1 }
        cluster.add(t)
        clusterEnd = maxOf(clusterEnd, t.third)
    }
    flush()
    return out
}

/** Distinct days the events touch, in order. All-day events cover each day of their range (end is exclusive). */
internal fun daysOf(events: List<CardEvent>): List<LocalDate> {
    val days = sortedSetOf<LocalDate>()
    for (e in events) {
        var d = e.start.toLocalDate()
        val last = if (e.allDay) {
            // All-day events end at midnight of the day after; keep at least the start day.
            val l = e.end.toLocalDate().let { if (e.end.toLocalTime().toSecondOfDay() == 0) it.minusDays(1) else it }
            if (l < d) d else l
        } else e.end.let { if (it.toLocalTime().toSecondOfDay() == 0 && it.toLocalDate() > d) it.toLocalDate().minusDays(1) else it.toLocalDate() }
        var n = 0
        while (d <= last && n++ < 14) { days.add(d); d = d.plusDays(1) }
    }
    return days.toList()
}

private val HOUR_HEIGHT = 46.dp
private val LABEL_WIDTH = 38.dp

@Composable
private fun eventColor(index: Int): Color =
    listOf(NeonCyan, ElectricPurple, AccentPink, ReconnectingYellow, ConnectedGreen)[index % 5]

private fun hh(min: Int) = "%02d:%02d".format(min / 60 % 24, min % 60)

/** A mini calendar: one day view (all-day chips plus an hour timeline) for each day that has events. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CalendarCard(events: List<CardEvent>, modifier: Modifier = Modifier) {
    val days = daysOf(events).take(4)
    val colorOf = events.withIndex().associate { it.value to it.index }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        days.forEach { day ->
            val dayEvents = events.filter { e ->
                val covers = e.start.toLocalDate() <= day && (e.end.toLocalDate() > day || (e.end.toLocalDate() == day && e.end.toLocalTime().toSecondOfDay() > 0) || e.start.toLocalDate() == day)
                covers && !(e.allDay && e.end.toLocalDate() <= day && e.start.toLocalDate() < day)
            }
            DayView(day, dayEvents, colorOf)
        }
        if (daysOf(events).size > days.size) {
            Text("+ ${daysOf(events).size - days.size} more days", color = TextTertiary, fontSize = 12.sp)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DayView(day: LocalDate, events: List<CardEvent>, colorOf: Map<CardEvent, Int>) {
    val accent = NeonCyan
    val onAccent = OnAccent
    val textPrimary = TextPrimary
    val textSecondary = TextSecondary
    val textTertiary = TextTertiary
    val line = textTertiary.copy(alpha = 0.18f)
    val allDay = events.filter { it.allDay }
    val placed = placeOnDay(events, day)
    val isToday = day == LocalDate.now()

    Column(
        Modifier.fillMaxWidth()
            .background(textPrimary.copy(alpha = 0.05f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(
                Modifier.size(46.dp).background(if (isToday) accent else accent.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(day.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()).uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                    color = if (isToday) onAccent else textSecondary)
                Text("${day.dayOfMonth}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (isToday) onAccent else textPrimary)
            }
            Column(Modifier.weight(1f)) {
                Text(day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()), fontWeight = FontWeight.SemiBold, color = textPrimary,
                    style = MaterialTheme.typography.titleSmall)
                Text("${events.size} ${if (events.size == 1) "event" else "events"}" + if (isToday) " · today" else "", color = textSecondary, fontSize = 12.sp)
            }
        }

        if (allDay.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                allDay.forEach { e ->
                    val c = eventColor(colorOf[e] ?: 0)
                    Text(
                        e.title, color = textPrimary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.background(c.copy(alpha = 0.22f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        if (placed.isNotEmpty()) {
            val startH = (placed.minOf { it.fromMin } / 60 - 1).coerceAtLeast(0)
            val endH = ((placed.maxOf { it.toMin } + 59) / 60 + 1).coerceAtMost(24).coerceAtLeast(startH + 3)
            val height = HOUR_HEIGHT * (endH - startH)
            BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
                val trackWidth = maxWidth - LABEL_WIDTH - 6.dp
                for (h in startH..endH) {
                    val y = HOUR_HEIGHT * (h - startH)
                    Text("%02d:00".format(h % 24), fontSize = 10.sp, color = textTertiary,
                        modifier = Modifier.offset(y = (y - 7.dp).coerceAtLeast(0.dp)).width(LABEL_WIDTH))
                    Box(Modifier.offset(x = LABEL_WIDTH + 4.dp, y = y).width(trackWidth + 2.dp).height(1.dp).background(line))
                }
                placed.forEach { p ->
                    val c = eventColor(colorOf[p.event] ?: 0)
                    val top = HOUR_HEIGHT * ((p.fromMin - startH * 60) / 60f)
                    val h = (HOUR_HEIGHT * ((p.toMin - p.fromMin) / 60f)).coerceAtLeast(30.dp)
                    val w: Dp = trackWidth / p.lanes
                    Row(
                        Modifier.offset(x = LABEL_WIDTH + 6.dp + w * p.lane, y = top + 1.dp)
                            .width(w - 3.dp).height(h - 2.dp)
                            .background(c.copy(alpha = 0.22f), RoundedCornerShape(8.dp)),
                    ) {
                        Box(Modifier.width(4.dp).height(h - 2.dp).background(c, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)))
                        Column(Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) {
                            Text(p.event.title, color = textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (h > 44.dp) {
                                Text(hh(p.fromMin) + "–" + hh(p.toMin), color = textSecondary, fontSize = 10.sp, maxLines = 1)
                            }
                            if (h > 62.dp && p.event.location.isNotBlank()) {
                                Text(p.event.location, color = textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (isToday) {
                    val now = LocalDateTime.now()
                    val m = now.hour * 60 + now.minute
                    if (m in (startH * 60)..(endH * 60)) {
                        Box(Modifier.offset(x = LABEL_WIDTH, y = HOUR_HEIGHT * ((m - startH * 60) / 60f)).width(trackWidth + 6.dp).height(2.dp).background(DisconnectedRed))
                    }
                }
            }
        }
    }
}
