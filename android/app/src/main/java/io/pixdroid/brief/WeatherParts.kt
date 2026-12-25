package io.pixdroid.brief

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the weather card can show besides the current weather, each one switched on or off in Preferences. */
val WEATHER_PARTS = listOf(
    "summary" to "Summary",
    "feels" to "Feels like",
    "outlook" to "Tomorrow's outlook",
    "rain" to "Rain chance, next hours",
    "hourly" to "Hourly forecast (48 h)",
    "vsyesterday" to "Today vs yesterday",
    "week" to "7-day strip",
    "daily" to "15-day list",
    "running" to "Running",
    "uv" to "UV index",
    "humidity" to "Humidity",
    "wind" to "Wind",
    "dew" to "Dew point",
    "pressure" to "Pressure",
    "visibility" to "Visibility",
    "sun" to "Sunrise and sunset",
    "moon" to "Moon",
    "aqi" to "Air quality",
    "pollen" to "Pollen",
)

/** What the card showed before the parts existed, so nobody's brief changes until they choose. */
val DEFAULT_WEATHER_PARTS = setOf("outlook", "rain", "week")

data class HourTemp(val time: LocalDateTime, val code: Int, val temp: Int, val pop: Int, val day: Boolean)

/** The measurements behind the optional parts. Everything is nullable: a part with no data is simply left out. */
data class WeatherDetails(
    val feels: Int? = null,
    val humidity: Int? = null,
    val humidityYesterday: Int? = null,
    val windKmh: Int? = null,
    val windDeg: Int? = null,
    val dew: Int? = null,
    val pressure: Int? = null,
    val pressureChange3h: Double? = null,
    val visibilityKm: Double? = null,
    val uv: Int? = null,
    val uvMax: Int? = null,
    val tempYesterdaySameHour: Int? = null,
    val yesterdayHi: Int? = null,
    val yesterdayLo: Int? = null,
    val sunrise: LocalDateTime? = null,
    val sunset: LocalDateTime? = null,
    val sunriseTomorrow: LocalDateTime? = null,
    val hours48: List<HourTemp> = emptyList(),
)

data class Pollen(val name: String, val value: Int, val level: String)

/** Data from the two small extra services (air quality, moon). */
data class WeatherExtras(
    val aqi: Int? = null,
    val pollen: List<Pollen> = emptyList(),
    val pollenChecked: Boolean = false,
    val moonrise: String? = null,
    val moonset: String? = null,
    val moonDegrees: Double? = null,
)

internal fun JsonObject.nums(k: String): List<Double?> = (this[k] as? JsonArray)?.map { it.jsonPrimitive.doubleOrNull }.orEmpty()
internal fun JsonObject.strs(k: String): List<String> = (this[k] as? JsonArray)?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()

private fun parseTime(s: String?): LocalDateTime? = s?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

/** Reads the measurements out of Open-Meteo's answer. [start] is the hourly index of the current hour, [todayIdx] the daily index of today. */
internal fun buildDetails(cur: JsonObject, hourly: JsonObject, daily: JsonObject, start: Int, todayIdx: Int, week: List<DayForecast>): WeatherDetails {
    fun JsonObject.cur(k: String) = this[k]?.jsonPrimitive?.doubleOrNull
    val times = hourly.strs("time")
    val temps = hourly.nums("temperature_2m")
    val rh = hourly.nums("relative_humidity_2m")
    val dew = hourly.nums("dew_point_2m")
    val pm = hourly.nums("pressure_msl")
    val vis = hourly.nums("visibility")
    val uv = hourly.nums("uv_index")
    val pops = hourly.nums("precipitation_probability")
    val codes = hourly.nums("weather_code")
    val isDay = hourly.nums("is_day")
    fun at(l: List<Double?>, i: Int) = if (start >= 0) l.getOrNull(i) else null
    val s = start
    val hours48 = if (s < 0) emptyList() else (s until minOf(s + 48, times.size)).mapNotNull { i ->
        val t = parseTime(times[i]) ?: return@mapNotNull null
        val temp = temps.getOrNull(i) ?: return@mapNotNull null
        HourTemp(t, codes.getOrNull(i)?.toInt() ?: 0, temp.roundToInt(), pops.getOrNull(i)?.toInt() ?: 0, isDay.getOrNull(i)?.let { it == 1.0 } ?: (t.hour in 6..19))
    }
    val sunrises = daily.strs("sunrise")
    val sunsets = daily.strs("sunset")
    val uvMaxes = daily.nums("uv_index_max")
    return WeatherDetails(
        feels = cur.cur("apparent_temperature")?.roundToInt(),
        humidity = cur.cur("relative_humidity_2m")?.roundToInt() ?: at(rh, s)?.roundToInt(),
        humidityYesterday = if (s >= 24) rh.getOrNull(s - 24)?.roundToInt() else null,
        windKmh = cur.cur("wind_speed_10m")?.roundToInt(),
        windDeg = cur.cur("wind_direction_10m")?.roundToInt(),
        dew = at(dew, s)?.roundToInt(),
        pressure = (cur.cur("pressure_msl") ?: at(pm, s))?.roundToInt(),
        pressureChange3h = if (s >= 3) { val a = pm.getOrNull(s); val b = pm.getOrNull(s - 3); if (a != null && b != null) a - b else null } else null,
        visibilityKm = at(vis, s)?.let { it / 1000.0 },
        uv = at(uv, s)?.roundToInt(),
        uvMax = uvMaxes.getOrNull(todayIdx)?.roundToInt(),
        tempYesterdaySameHour = if (s >= 24) temps.getOrNull(s - 24)?.roundToInt() else null,
        yesterdayHi = week.getOrNull(todayIdx - 1)?.hi,
        yesterdayLo = week.getOrNull(todayIdx - 1)?.lo,
        sunrise = parseTime(sunrises.getOrNull(todayIdx)),
        sunset = parseTime(sunsets.getOrNull(todayIdx)),
        sunriseTomorrow = parseTime(sunrises.getOrNull(todayIdx + 1)),
        hours48 = hours48,
    )
}

// ── Words for the numbers ────────────────────────────────────────────────

private val COMPASS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
fun compass(deg: Int): String = COMPASS[(((deg % 360) + 360) % 360 / 22.5 + 0.5).toInt() % 16]

fun windWords(kmh: Int): String = when {
    kmh < 12 -> "It's calm"
    kmh < 20 -> "Gentle breeze"
    kmh < 29 -> "Moderate breeze"
    kmh < 39 -> "Fresh breeze"
    kmh < 50 -> "Strong wind"
    else -> "Very windy"
}

fun dewWords(dew: Int): String = when {
    dew < 5 -> "Very low dew point"
    dew < 10 -> "Low dew point, dry air"
    dew < 16 -> "Comfortable"
    dew < 19 -> "A bit humid"
    dew < 22 -> "Humid"
    else -> "Oppressive"
}

fun uvWords(uv: Int): String = when {
    uv <= 2 -> "Low"
    uv <= 5 -> "Moderate"
    uv <= 7 -> "High"
    uv <= 10 -> "Very high"
    else -> "Extreme"
}

fun aqiWords(aqi: Int): String = when {
    aqi <= 50 -> "Good"
    aqi <= 100 -> "Moderate"
    aqi <= 150 -> "Unhealthy for sensitive groups"
    aqi <= 200 -> "Unhealthy"
    aqi <= 300 -> "Very unhealthy"
    else -> "Hazardous"
}

fun pressureWords(change3h: Double?): String = when {
    change3h == null -> "Pressure"
    change3h >= 1.6 -> "Currently rising rapidly"
    change3h >= 0.5 -> "Currently rising"
    change3h > -0.5 -> "Steady"
    change3h > -1.6 -> "Currently falling"
    else -> "Currently falling rapidly"
}

fun humidityWords(now: Int, yesterday: Int?): String = when {
    yesterday == null -> if (now < 30) "Dry" else if (now <= 60) "Comfortable" else if (now <= 75) "A bit humid" else "Very humid"
    now - yesterday >= 5 -> "Higher than yesterday"
    yesterday - now >= 5 -> "Lower than yesterday"
    else -> "About the same as yesterday"
}

/** "Almost the same as yesterday" with the change in degrees, e.g. "1°↓". */
fun vsYesterday(now: Int, yesterdaySameHour: Int?): Pair<String, String>? {
    val y = yesterdaySameHour ?: return null
    val d = now - y
    val words = when {
        abs(d) <= 1 -> "Almost the same as yesterday"
        d > 0 -> "Warmer than yesterday"
        else -> "Cooler than yesterday"
    }
    return words to (if (d == 0) "0°" else "${abs(d)}°" + if (d > 0) "↑" else "↓")
}

fun visibilityWords(km: Double): String = when {
    km >= 10 -> "Unlimited visibility"
    km >= 4 -> "Good visibility"
    km >= 1 -> "Reduced visibility"
    else -> "Poor visibility"
}

fun pollenLevel(grainsPerM3: Int): String = when {
    grainsPerM3 < 10 -> "Low"
    grainsPerM3 < 50 -> "Moderate"
    grainsPerM3 < 200 -> "High"
    else -> "Very high"
}

/** How good an hour is for running: 2 good, 1 so-so, 0 not good. Temperature, rain chance, wind and, when known, air quality. */
fun runScore(temp: Int, pop: Int, windKmh: Int?, aqi: Int?): Int {
    val wind = windKmh ?: 0
    if (temp !in 0..30 || pop > 60 || wind > 35 || (aqi != null && aqi > 150)) return 0
    return if (temp in 6..22 && pop <= 30 && wind <= 25 && (aqi == null || aqi <= 100)) 2 else 1
}

fun runEmoji(score: Int) = when (score) { 2 -> "🙂"; 1 -> "😐"; else -> "🙁" }

fun runWords(first: Int) = when (first) { 2 -> "Fair weather for running right now"; 1 -> "Running is OK right now"; else -> "Not a good time for running" }

// ── Sun and moon ─────────────────────────────────────────────────────────

/** "Sunset will be at 16:40" before sunset, "Sunrise tomorrow at 06:37" after it. */
fun sunLine(now: LocalDateTime, d: WeatherDetails): String? {
    val set = d.sunset ?: return null
    val rise = d.sunrise
    return when {
        rise != null && now.isBefore(rise) -> "Sunrise will be at %02d:%02d".format(rise.hour, rise.minute)
        now.isBefore(set) -> "Sunset will be at %02d:%02d".format(set.hour, set.minute)
        d.sunriseTomorrow != null -> "Sunrise tomorrow at %02d:%02d".format(d.sunriseTomorrow.hour, d.sunriseTomorrow.minute)
        else -> null
    }
}

/** How far the sun is along its way between sunrise (0) and sunset (1), or null at night. */
fun sunProgress(now: LocalDateTime, d: WeatherDetails): Float? {
    val a = d.sunrise ?: return null
    val b = d.sunset ?: return null
    if (now.isBefore(a) || now.isAfter(b)) return null
    val total = java.time.Duration.between(a, b).seconds.toFloat()
    return if (total <= 0) null else (java.time.Duration.between(a, now).seconds / total).coerceIn(0f, 1f)
}

private const val SYNODIC_DAYS = 29.530588853

/** Moon phase as degrees: 0 new moon, 90 first quarter, 180 full, 270 last quarter. Good to within a few hours. */
fun moonDegrees(date: LocalDate): Double {
    // A known new moon: 2000-01-06 18:14 UTC (JD 2451550.26)
    val jd = date.toEpochDay() + 2440587.5 + 0.5
    val days = (jd - 2451550.26) % SYNODIC_DAYS
    return ((if (days < 0) days + SYNODIC_DAYS else days) / SYNODIC_DAYS) * 360.0
}

fun moonName(deg: Double): String = when (((deg + 22.5) / 45).toInt() % 8) {
    0 -> "New moon"; 1 -> "Waxing crescent"; 2 -> "First quarter"; 3 -> "Waxing gibbous"
    4 -> "Full moon"; 5 -> "Waning gibbous"; 6 -> "Last quarter"; else -> "Waning crescent"
}

fun moonEmoji(deg: Double): String = listOf("🌑", "🌒", "🌓", "🌔", "🌕", "🌖", "🌗", "🌘")[((deg + 22.5) / 45).toInt() % 8]

// ── The two extra services ───────────────────────────────────────────────

/** Open-Meteo air quality: {"current":{"us_aqi":71,"grass_pollen":..}}. Pollen is only measured in Europe, elsewhere it is null. */
fun parseAir(json: String): WeatherExtras? = try {
    val cur = Json.parseToJsonElement(json).jsonObject["current"]!!.jsonObject
    fun v(k: String) = cur[k]?.jsonPrimitive?.doubleOrNull
    val pollen = listOf("Tree" to listOf("alder_pollen", "birch_pollen", "olive_pollen"), "Grass" to listOf("grass_pollen"), "Ragweed" to listOf("ragweed_pollen", "mugwort_pollen"))
        .mapNotNull { (name, keys) ->
            val vals = keys.mapNotNull { v(it) }
            if (vals.isEmpty()) null else vals.max().roundToInt().let { Pollen(name, it, pollenLevel(it)) }
        }
    WeatherExtras(aqi = v("us_aqi")?.roundToInt(), pollen = pollen, pollenChecked = true)
} catch (_: Exception) { null }

/** MET Norway moon: {"properties":{"moonrise":{"time":"2026-12-21T03:32+02:00"},"moonset":{...},"moonphase":123.4}}. */
fun parseMoon(json: String): WeatherExtras? = try {
    val p = Json.parseToJsonElement(json).jsonObject["properties"]!!.jsonObject
    fun clock(k: String): String? = p[k]?.jsonObject?.get("time")?.jsonPrimitive?.contentOrNull?.let { Regex("T(\\d\\d:\\d\\d)").find(it)?.groupValues?.get(1) }
    WeatherExtras(moonrise = clock("moonrise"), moonset = clock("moonset"), moonDegrees = p["moonphase"]?.jsonPrimitive?.doubleOrNull)
} catch (_: Exception) { null }

fun WeatherExtras.plus(o: WeatherExtras?): WeatherExtras = if (o == null) this else WeatherExtras(
    aqi ?: o.aqi, pollen.ifEmpty { o.pollen }, pollenChecked || o.pollenChecked, moonrise ?: o.moonrise, moonset ?: o.moonset, moonDegrees ?: o.moonDegrees,
)

/** The weather card as short text lines for the widget and the pop-up: only the parts that are switched on. */
fun weatherWidgetLines(w: WeatherBrief, parts: Set<String>, now: LocalDateTime): List<String> {
    val sky = skyFor(w.code, w.day)
    val d = w.details
    val out = ArrayList<String>()
    out += "${w.temp}° ${sky.text} · ↑${w.hi}° ↓${w.lo}°" + (if ("feels" in parts && d.feels != null) " · feels ${d.feels}°" else "") + " · ${w.place}"
    if ("summary" in parts) out += "${sky.text}. Highs ${w.hi}° and lows ${w.lo}°."
    if ("outlook" in parts) out += w.outlook
    val hourly = "hourly" in parts && d.hours48.size > 3
    if ("rain" in parts && !hourly) out += "Rain chance: " + w.hours.take(4).joinToString(" · ") { "${it.label.take(2)}h ${it.pop}%" }
    // Every third hour, with the highest rain chance of the three so a shower in between still shows.
    if ("hourly" in parts) out += "Next hours: " + d.hours48.drop(1).windowed(3, 3).take(4).joinToString(" · ") { three ->
        val h = three.last()
        "%02dh %s%d°".format(h.time.hour, skyFor(h.code, h.day).emoji, h.temp) + if ("rain" in parts) " ☂${three.maxOf { it.pop }}%" else ""
    }
    if ("vsyesterday" in parts) vsYesterday(w.temp, d.tempYesterdaySameHour)?.let { out += "${it.first} (${it.second})" }
    if ("week" in parts && ("daily" !in parts || w.weekLong.size < 2)) out += "Week: " + w.week.drop(1).take(4).joinToString(" · ") { "${it.label} ${skyFor(it.code).emoji}${it.hi}°" }
    if ("daily" in parts) out += "Days: " + w.weekLong.drop(1).take(6).joinToString(" · ") { "${it.label} ${it.hi}°/${it.lo}°" }
    if ("running" in parts && d.hours48.isNotEmpty()) {
        val s = d.hours48.take(3).map { runScore(it.temp, it.pop, d.windKmh, w.extras.aqi) }
        out += "Running: ${runWords(s.first())} ${s.joinToString("") { runEmoji(it) }}"
    }
    val small = listOfNotNull(
        d.uv?.takeIf { "uv" in parts }?.let { "UV ${uvWords(it)}" },
        d.humidity?.takeIf { "humidity" in parts }?.let { "Humidity $it%" },
        d.windKmh?.takeIf { "wind" in parts }?.let { "Wind $it km/h" + (d.windDeg?.let { deg -> " ${compass(deg)}" } ?: "") },
        d.dew?.takeIf { "dew" in parts }?.let { "Dew point $it°" },
        d.pressure?.takeIf { "pressure" in parts }?.let { "Pressure $it mb" },
        d.visibilityKm?.takeIf { "visibility" in parts }?.let { "Visibility %.0f km".format(java.util.Locale.US, it) },
    )
    if (small.isNotEmpty()) out += small.joinToString(" · ")
    if ("sun" in parts) sunLine(now, d)?.let { out += it }
    if ("moon" in parts) {
        val deg = w.extras.moonDegrees ?: moonDegrees(now.toLocalDate())
        out += "${moonEmoji(deg)} ${moonName(deg)}" + listOfNotNull(w.extras.moonrise?.let { "↑$it" }, w.extras.moonset?.let { "↓$it" }).joinToString(" ", prefix = " ")
    }
    if ("aqi" in parts) w.extras.aqi?.let { out += "Air quality: ${aqiWords(it)} ($it)" }
    if ("pollen" in parts && w.extras.pollen.isNotEmpty()) out += "Pollen: " + w.extras.pollen.joinToString(" · ") { "${it.name} ${it.level}" }
    return out.filter { it.isNotBlank() && !it.endsWith(": ") }
}
