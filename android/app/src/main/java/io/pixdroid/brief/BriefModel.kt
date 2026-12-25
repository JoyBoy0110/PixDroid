package io.pixdroid.brief

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Time of day, which decides the title of the brief ("Good morning", "Late night recap"). */
enum class Part { MORNING, AFTERNOON, EVENING, NIGHT }

fun partOf(hour: Int): Part = when (hour) {
    in 5..11 -> Part.MORNING
    in 12..16 -> Part.AFTERNOON
    in 17..21 -> Part.EVENING
    else -> Part.NIGHT
}

fun greetingFor(part: Part): String = when (part) {
    Part.MORNING -> "Good morning"
    Part.AFTERNOON -> "Good afternoon"
    Part.EVENING -> "Good evening"
    Part.NIGHT -> "Late night recap"
}

fun subtitleFor(part: Part): String = when (part) {
    Part.MORNING -> "Here's what's ahead today."
    Part.AFTERNOON -> "Here's what's left of your day."
    Part.EVENING -> "Time to slow down. Here's what's next."
    Part.NIGHT -> "Time to wrap up the day. Sweet dreams."
}

/** The colour wash of each time of day, laid over the chosen appearance style (ARGB). */
fun tintFor(part: Part): Int = when (part) {
    Part.MORNING -> 0xFFFFAA5A
    Part.AFTERNOON -> 0xFF3C8CFF
    Part.EVENING -> 0xFFEB5A96
    Part.NIGHT -> 0xFF6E50DC
}.toInt()

/** A WMO weather code as an emoji and words. */
data class Sky(val emoji: String, val text: String)

fun skyFor(code: Int, day: Boolean = true): Sky = when (code) {
    0 -> if (day) Sky("☀️", "Clear") else Sky("🌙", "Clear")
    1 -> if (day) Sky("🌤️", "Mostly sunny") else Sky("🌙", "Mostly clear")
    2 -> Sky("⛅", "Partly cloudy")
    3 -> Sky("☁️", "Cloudy")
    45, 48 -> Sky("🌫️", "Fog")
    in 51..57 -> Sky("🌦️", "Drizzle")
    in 61..67 -> Sky("🌧️", "Rain")
    in 71..77 -> Sky("❄️", "Snow")
    in 80..82 -> Sky("🌦️", "Showers")
    85, 86 -> Sky("🌨️", "Snow showers")
    in 95..99 -> Sky("⛈️", "Thunderstorm")
    else -> Sky("🌡️", "Weather")
}

data class HourPop(val label: String, val code: Int, val pop: Int, val day: Boolean)
data class DayForecast(val label: String, val code: Int, val hi: Int, val lo: Int, val pop: Int? = null)

data class WeatherBrief(
    val place: String,
    val temp: Int,
    val code: Int,
    val day: Boolean,
    val hi: Int,
    val lo: Int,
    val outlook: String,
    val hours: List<HourPop>,
    val week: List<DayForecast>,
    /** Up to 15 days from today (the 7-day strip is its first 7). */
    val weekLong: List<DayForecast> = emptyList(),
    val details: WeatherDetails = WeatherDetails(),
    val extras: WeatherExtras = WeatherExtras(),
)

/** The sentence under "Tomorrow's outlook", e.g. "Mostly sunny tomorrow. High of 18°". */
fun outlookFor(code: Int, hi: Int, tomorrow: Boolean = true): String =
    "${skyFor(code).text} ${if (tomorrow) "tomorrow" else "today"}. High of $hi°"

/** Reads Open-Meteo's forecast JSON (current, hourly, daily with timezone=auto). Null if it is not usable. */
fun parseWeather(json: String, place: String, now: LocalDateTime): WeatherBrief? = try {
    val root = Json.parseToJsonElement(json).jsonObject
    val cur = root["current"]!!.jsonObject
    val daily = root["daily"]!!.jsonObject
    val hourly = root["hourly"]!!.jsonObject
    val dates = daily.strs("time")
    val his = daily.nums("temperature_2m_max")
    val los = daily.nums("temperature_2m_min")
    val codes = daily.nums("weather_code")
    val popMax = daily.nums("precipitation_probability_max")
    // With past_days=1 the first day is yesterday: find today by its date.
    val todayIdx = dates.indexOf(now.toLocalDate().toString()).coerceAtLeast(0)
    val allDays = dates.indices.map { i ->
        val d = runCatching { LocalDate.parse(dates[i]) }.getOrNull()
        val hi = his.getOrNull(i)
        val lo = los.getOrNull(i)
        if (d == null || hi == null || lo == null) null else DayForecast(
            when {
                i == todayIdx -> "Today"
                i == todayIdx - 1 -> "Yesterday"
                else -> d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            },
            codes.getOrNull(i)?.toInt() ?: 0, Math.round(hi).toInt(), Math.round(lo).toInt(), popMax.getOrNull(i)?.toInt(),
        )
    }
    val weekLong = allDays.drop(todayIdx).takeWhile { it != null }.filterNotNull().take(15)
    val week = weekLong.take(7)
    if (week.isEmpty()) return null

    val times = hourly.strs("time")
    val pops = hourly.nums("precipitation_probability")
    val hcodes = hourly.nums("weather_code")
    val start = times.indexOfFirst { runCatching { !LocalDateTime.parse(it).isBefore(now.withMinute(0).withSecond(0).withNano(0)) }.getOrDefault(false) }
    val hours = if (start < 0) emptyList() else (start until minOf(start + 6, times.size)).map { i ->
        val t = LocalDateTime.parse(times[i])
        HourPop("%02d:00".format(t.hour), hcodes.getOrNull(i)?.toInt() ?: 0, pops.getOrNull(i)?.toInt() ?: 0, t.hour in 6..19)
    }
    val tomorrow = week.getOrNull(1)
    WeatherBrief(
        details = buildDetails(cur, hourly, daily, start, todayIdx, allDays.map { it ?: DayForecast("", 0, 0, 0) }),
        weekLong = weekLong,
        place = place,
        temp = Math.round(cur["temperature_2m"]!!.jsonPrimitive.double).toInt(),
        code = cur["weather_code"]?.jsonPrimitive?.intOrNull ?: 0,
        day = (cur["is_day"]?.jsonPrimitive?.intOrNull ?: 1) == 1,
        hi = week[0].hi, lo = week[0].lo,
        outlook = tomorrow?.let { outlookFor(it.code, it.hi) } ?: outlookFor(week[0].code, week[0].hi, tomorrow = false),
        hours = hours, week = week,
    )
} catch (_: Exception) { null }

/** Short, readable "next alarm" line: "Tomorrow 09:05" or "Today 18:30" or "Sun 07:00". */
fun alarmLabel(whenMs: Long, nowMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Pair<String, String> {
    val t = java.time.Instant.ofEpochMilli(whenMs).atZone(zone)
    val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val day = when (t.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> t.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
    }
    return "%02d:%02d".format(t.hour, t.minute) to day
}

/** "WhatsApp 5 · Gmail 2" from (app, count) pairs, busiest first, at most [max] apps. */
fun notificationSummary(counts: Map<String, Int>, max: Int = 4): String =
    counts.entries.sortedByDescending { it.value }.take(max).joinToString(" · ") { "${it.key} ${it.value}" }

val DayOfWeek.sundayFirstIndex: Int get() = value % 7
