package io.pixdroid.feature.chat.component

import io.pixdroid.core.ui.theme.LocalPixPalette
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pixdroid.core.ui.theme.AccentPink
import io.pixdroid.core.ui.theme.ConnectedGreen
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

/** A timed event of one day, clipped to it: minutes from midnight. */
internal data class DayItem(val event: CardEvent, val fromMin: Int, val toMin: Int)

/** The timed events of [day] in order (all-day ones excluded), clipped to the day. */
internal fun agendaForDay(events: List<CardEvent>, day: LocalDate): List<DayItem> =
    events.filter { !it.allDay && it.start.toLocalDate() <= day && it.end.toLocalDate() >= day }
        .map {
            val from = if (it.start.toLocalDate() < day) 0 else it.start.hour * 60 + it.start.minute
            val to = if (it.end.toLocalDate() > day) 24 * 60 else (it.end.hour * 60 + it.end.minute).coerceAtLeast(from + 1)
            DayItem(it, from, to.coerceAtMost(24 * 60))
        }
        .sortedWith(compareBy({ it.fromMin }, { it.toMin }))

/** "3h", "45m", "1h 30m". */
internal fun durationText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}m"
        m == 0 -> "${h}h"
        else -> "${h}h ${m}m"
    }
}

/** Distinct days the events touch, in order. All-day events cover each day of their range (end is exclusive). */
internal fun daysOf(events: List<CardEvent>): List<LocalDate> {
    val days = sortedSetOf<LocalDate>()
    for (e in events) {
        var d = e.start.toLocalDate()
        val endsAtMidnight = e.end.toLocalTime().toSecondOfDay() == 0 && e.end.toLocalDate() > d
        val last = if (endsAtMidnight) e.end.toLocalDate().minusDays(1) else e.end.toLocalDate()
        var n = 0
        while (d <= last && n++ < 14) { days.add(d); d = d.plusDays(1) }
    }
    return days.toList()
}

/** Does [e] belong on [day]'s card (timed events on their days, all-day events on each day of their range)? */
internal fun onDay(e: CardEvent, day: LocalDate): Boolean {
    val endsAtMidnight = e.end.toLocalTime().toSecondOfDay() == 0 && e.end.toLocalDate() > e.start.toLocalDate()
    val last = if (endsAtMidnight) e.end.toLocalDate().minusDays(1) else e.end.toLocalDate()
    return day >= e.start.toLocalDate() && day <= last
}

private val CardWhite: Color @Composable get() = LocalPixPalette.current.card
private val CardInk: Color @Composable get() = TextPrimary
private val CardInkSoft: Color @Composable get() = TextPrimary.copy(alpha = 0.65f)

/** The fill of an event card. A see-through style stays see-through: forcing it solid put white text on white. */
internal fun eventCardFill(card: Color, past: Boolean): Color = if (past) card.copy(alpha = card.alpha * 0.62f) else card

@Composable
private fun eventColor(index: Int): Color =
    listOf(Color(0xFF2563EB), Color(0xFF7C3AED), Color(0xFFDB2777), Color(0xFFF59E0B), Color(0xFF16A34A))[index % 5]

private fun hh(min: Int) = "%02d:%02d".format(min / 60 % 24, min % 60)

/** A mini calendar: for each day with events, a dated header, all-day pills and a timeline of event cards. */
@Composable
fun CalendarCard(events: List<CardEvent>, modifier: Modifier = Modifier) {
    val allDays = daysOf(events)
    val days = allDays.take(4)
    val colorOf = events.withIndex().associate { it.value to it.index }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        stripWeeks(allDays, java.time.temporal.WeekFields.of(Locale.getDefault()).firstDayOfWeek)?.let { WeekStrip(it, allDays) }
        days.forEach { day -> DayView(day, events.filter { onDay(it, day) }, colorOf) }
        if (allDays.size > days.size) {
            Text("+ ${allDays.size - days.size} more days", color = TextTertiary, fontSize = 12.sp)
        }
    }
}

/**
 * The weeks to draw above the day list: from the week of the first busy day to the week of the last one,
 * starting each week on [firstDay] (the phone's setting, Sunday in Israel). Null when the days span more than
 * [maxWeeks] weeks, because then a strip stops being a quick overview.
 */
internal fun stripWeeks(busy: List<LocalDate>, firstDay: java.time.DayOfWeek, maxWeeks: Int = 3): List<List<LocalDate>>? {
    if (busy.isEmpty()) return null
    fun weekStart(d: LocalDate) = d.minusDays(((d.dayOfWeek.value - firstDay.value + 7) % 7).toLong())
    val start = weekStart(busy.min())
    val weeks = ((weekStart(busy.max()).toEpochDay() - start.toEpochDay()) / 7).toInt() + 1
    if (weeks > maxWeeks) return null
    return (0 until weeks).map { w -> (0..6).map { start.plusDays((w * 7 + it).toLong()) } }
}

/** The weeks the shown days fall in; days that have events are filled in, today is outlined. */
@Composable
private fun WeekStrip(weeks: List<List<LocalDate>>, busy: List<LocalDate>) {
    val textPrimary = TextPrimary
    val textTertiary = TextTertiary
    val accent = NeonCyan
    val onAccent = OnAccent
    val today = LocalDate.now()
    Column(
        Modifier.fillMaxWidth().background(textPrimary.copy(alpha = 0.06f), RoundedCornerShape(18.dp)).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            weeks.first().forEach { d ->
                Text(
                    d.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), fontSize = 11.sp, color = textTertiary,
                    modifier = Modifier.width(38.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        weeks.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                week.forEach { d ->
                    val has = d in busy
                    Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.size(30.dp).background(if (has) accent else Color.Transparent, RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${d.dayOfMonth}", fontSize = 14.sp, fontWeight = if (has || d == today) FontWeight.Bold else FontWeight.Normal,
                                color = if (has) onAccent else if (d == today) accent else textPrimary.copy(alpha = 0.75f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun dayTitle(day: LocalDate): String {
    val today = LocalDate.now()
    val name = day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + ", " +
        day.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + day.dayOfMonth
    return when (day) {
        today -> "Today · $name"
        today.plusDays(1) -> "Tomorrow · $name"
        else -> name
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DayView(day: LocalDate, events: List<CardEvent>, colorOf: Map<CardEvent, Int>) {
    val textPrimary = TextPrimary
    val textSecondary = TextSecondary
    val textTertiary = TextTertiary
    val accent = NeonCyan
    val allDay = events.filter { it.allDay }
    val items = agendaForDay(events, day)
    val isToday = day == LocalDate.now()
    val nowMin = LocalDateTime.now().let { it.hour * 60 + it.minute }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Date header with a rule on each side.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(3.dp).background(textPrimary.copy(alpha = 0.55f), RoundedCornerShape(50)))
            Text(dayTitle(day), color = textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
            Box(Modifier.weight(1f).height(3.dp).background(textPrimary.copy(alpha = 0.55f), RoundedCornerShape(50)))
        }

        if (allDay.isNotEmpty()) {
            Text("On this day", color = textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            allDay.forEach { e ->
                val c = eventColor(colorOf[e] ?: 0)
                Row(
                    Modifier.fillMaxWidth().background(CardWhite, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(9.dp).background(c, RoundedCornerShape(50)))
                    Text(e.title, color = CardInk, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        items.forEachIndexed { i, it ->
            val c = eventColor(colorOf[it.event] ?: 0)
            val last = i == items.lastIndex
            val past = isToday && it.toMin <= nowMin
            val now = isToday && it.fromMin <= nowMin && nowMin < it.toMin
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Start time with a line running down to the next event.
                Column(Modifier.width(44.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(hh(it.fromMin), color = if (past) textTertiary else textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (!last) Box(Modifier.padding(top = 4.dp).width(2.dp).weight(1f).background(textPrimary.copy(alpha = 0.22f), RoundedCornerShape(50)))
                }
                val gap = if (last) 0 else items[i + 1].fromMin - it.toMin
                Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(eventCardFill(CardWhite, past), RoundedCornerShape(16.dp))
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.padding(start = 10.dp).width(4.dp).height(34.dp).background(c, RoundedCornerShape(50)))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp)) {
                        Text(it.event.title, color = CardInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(hh(it.fromMin) + " – " + hh(it.toMin), color = CardInkSoft, fontSize = 12.sp, maxLines = 1)
                        if (it.event.location.isNotBlank()) {
                            Text(it.event.location, color = CardInkSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Column(Modifier.padding(end = 12.dp), horizontalAlignment = Alignment.End) {
                        Text(durationText(it.toMin - it.fromMin), color = CardInkSoft, fontSize = 13.sp)
                        if (now) {
                            Text("now", color = OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 4.dp).background(accent, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp))
                        }
                    }
                }
                if (!last) {
                    if (gap >= 45) Text("${durationText(gap)} free", color = textTertiary, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp, top = 3.dp, bottom = 3.dp))
                    else Box(Modifier.height(10.dp))
                }
                }
            }
        }
    }
}
