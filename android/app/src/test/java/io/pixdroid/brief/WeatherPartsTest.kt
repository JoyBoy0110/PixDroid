package io.pixdroid.brief

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WeatherPartsTest {
    /** A forecast like Open-Meteo's with past_days=1: day 0 is yesterday (2026-12-20), 3 days, 72 hours. */
    private fun sample(): String {
        val days = listOf("2026-12-20", "2026-12-21", "2026-12-22", "2026-12-23")
        val hours = days.flatMap { d -> (0..23).map { "${d}T%02d:00".format(it) } }
        fun arr(n: Int, f: (Int) -> Number) = (0 until n).joinToString(",", "[", "]") { f(it).toString() }
        fun strs(l: List<String>) = l.joinToString(",", "[", "]") { "\"$it\"" }
        val n = hours.size
        return """{"current":{"temperature_2m":12.4,"apparent_temperature":10.6,"relative_humidity_2m":61,"weather_code":2,"is_day":1,"pressure_msl":1018.3,"wind_speed_10m":6.2,"wind_direction_10m":110},
"hourly":{"time":${strs(hours)},"temperature_2m":${arr(n) { 10 + (it % 24) / 4 }},"relative_humidity_2m":${arr(n) { 60 }},"dew_point_2m":${arr(n) { 6 }},
"precipitation_probability":${arr(n) { 20 }},"weather_code":${arr(n) { 2 }},"pressure_msl":${arr(n) { 1015 + it / 10.0 }},"visibility":${arr(n) { 24000 }},"uv_index":${arr(n) { 1 }},"is_day":${arr(n) { 1 }}},
"daily":{"time":${strs(days)},"weather_code":[1,2,3,61],"temperature_2m_max":[14,15,16,17],"temperature_2m_min":[8,9,10,11],
"sunrise":${strs(days.map { it + "T06:30" })},"sunset":${strs(days.map { it + "T16:40" })},"uv_index_max":[2,3,2,1],"precipitation_probability_max":[10,20,30,70]}}"""
    }

    private val now = LocalDateTime.of(2026, 12, 21, 10, 20)

    @Test
    fun todayIsFoundByDateWhenYesterdayComesFirst() {
        val w = parseWeather(sample(), "x", now)!!
        assertEquals("Today", w.week[0].label)
        assertEquals(15, w.hi)
        assertEquals(9, w.lo)
        assertEquals(3, w.week.size)
        assertEquals(70, w.weekLong.last().pop)
        assertEquals(14, w.details.yesterdayHi)
        assertEquals("10:00", w.hours[0].label)
    }

    @Test
    fun detailsAreFilledFromTheForecast() {
        val d = parseWeather(sample(), "x", now)!!.details
        assertEquals(11, d.feels)
        assertEquals(61, d.humidity)
        assertEquals(6, d.windKmh)
        assertEquals(110, d.windDeg)
        assertEquals(6, d.dew)
        assertEquals(24.0, d.visibilityKm!!, 0.01)
        assertEquals(3, d.uvMax)
        assertNotNull(d.tempYesterdaySameHour)
        assertEquals(48, d.hours48.size)
        assertEquals(10, d.hours48.first().time.hour)
        assertEquals(LocalDateTime.of(2026, 12, 21, 16, 40), d.sunset)
    }

    @Test
    fun wordsForTheNumbers() {
        assertEquals("ESE", compass(110))
        assertEquals("N", compass(359))
        assertEquals("Almost the same as yesterday" to "1°↓", vsYesterday(9, 10))
        assertEquals("Warmer than yesterday" to "3°↑", vsYesterday(13, 10))
        assertNull(vsYesterday(10, null))
        assertEquals("Good", aqiWords(40))
        assertEquals("Moderate", aqiWords(71))
        assertEquals("Low", uvWords(2))
        assertEquals("Unlimited visibility", visibilityWords(24.0))
        assertEquals("Low", pollenLevel(3))
    }

    @Test
    fun runningFollowsRainWindAndAir() {
        assertEquals(2, runScore(15, 10, 8, 40))
        assertEquals(1, runScore(27, 10, 8, null))
        assertEquals(0, runScore(15, 80, 8, null))
        assertEquals(0, runScore(15, 10, 8, 200))
    }

    @Test
    fun sunLineSwitchesAtSunset() {
        val d = parseWeather(sample(), "x", now)!!.details
        assertEquals("Sunset will be at 16:40", sunLine(now, d))
        assertTrue(sunLine(now.withHour(20), d)!!.startsWith("Sunrise tomorrow at 06:30"))
        assertTrue(sunProgress(now, d)!! in 0.3f..0.7f)
        assertNull(sunProgress(now.withHour(20), d))
    }

    @Test
    fun moonPhaseIsAboutRight() {
        // Full moon on 2026-12-24 (about), new moon about 2026-12-09.
        assertEquals("Full moon", moonName(moonDegrees(LocalDate.of(2026, 12, 24))))
        assertEquals("New moon", moonName(moonDegrees(LocalDate.of(2026, 12, 9))))
    }

    @Test
    fun airAndMoonServicesAreParsed() {
        val air = parseAir("""{"current":{"us_aqi":71,"birch_pollen":30.0,"grass_pollen":2.0,"alder_pollen":null}}""")!!
        assertEquals(71, air.aqi)
        assertTrue(air.pollen.any { it.name == "Grass" && it.level == "Low" })
        val moon = parseMoon("""{"properties":{"moonrise":{"time":"2026-12-21T14:05+02:00"},"moonset":{"time":"2026-12-21T03:12+02:00"},"moonphase":210.5}}""")!!
        assertEquals("14:05", moon.moonrise)
        assertEquals("03:12", moon.moonset)
        assertEquals(210.5, moon.moonDegrees!!, 0.01)
        assertNull(parseAir("nope"))
        assertNull(parseMoon("nope"))
    }

    @Test
    fun widgetLinesShowOnlyTheSwitchedOnParts() {
        val w = parseWeather(sample(), "Yavne", now)!!.copy(extras = WeatherExtras(aqi = 71))
        val basic = weatherWidgetLines(w, DEFAULT_WEATHER_PARTS, now).joinToString("\n")
        assertTrue(!basic.contains("UV") && !basic.contains("Air quality"))
        val more = weatherWidgetLines(w, setOf("feels", "uv", "humidity", "wind", "aqi", "sun"), now).joinToString("\n")
        assertTrue(more.contains("feels 11°"))
        assertTrue(more.contains("UV Low"))
        assertTrue(more.contains("Humidity 61%"))
        assertTrue(more.contains("Air quality: Moderate (71)"))
        assertTrue(more.contains("Sunset will be at 16:40"))
    }

    @Test
    fun widgetLinesMergeRainIntoHourlyAndWeekIntoDaily() {
        val w = parseWeather(sample(), "Yavne", now)!!
        val lines = weatherWidgetLines(w, setOf("rain", "hourly", "week", "daily"), now).joinToString("\n")
        assertTrue(!lines.contains("Rain chance") && !lines.contains("Week:"))
        assertTrue(lines.contains("☂20%") && lines.contains("Days:"))
    }
}
