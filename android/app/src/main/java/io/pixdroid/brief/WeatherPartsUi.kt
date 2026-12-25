package io.pixdroid.brief

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import java.time.LocalDateTime

private val SOFT: Color @Composable get() = TextSecondary
private val FAINT: Color @Composable get() = TextPrimary.copy(alpha = 0.10f)

@Composable
private fun Heading(text: String) = Text(text, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)

/** The switchable parts of the weather card, in the order of WEATHER_PARTS. [parts] says which are on. */
@Composable
internal fun WeatherParts(w: WeatherBrief, parts: Set<String>, now: LocalDateTime) {
    val d = w.details
    if ("summary" in parts) {
        Text("${skyFor(w.code, w.day).text}. Highs ${w.hi}° and lows ${w.lo}°.", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
    if ("outlook" in parts) Column {
        Text("Tomorrow's Outlook", color = TextSecondary, fontSize = 13.sp)
        Text(w.outlook, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
    // The hourly strip already shows the rain chance, so it covers the rain strip.
    val hourly = "hourly" in parts && d.hours48.isNotEmpty()
    if ("rain" in parts && !hourly && w.hours.isNotEmpty()) {
        Heading("Precipitation probability")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            w.hours.forEach { h ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(h.label, color = SOFT, fontSize = 11.sp)
                    Text(skyFor(h.code, h.day).emoji, fontSize = 20.sp)
                    Text("☂ ${h.pop}%", color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
    if (hourly) {
        Heading(if ("rain" in parts) "Hourly forecast and rain chance" else "Hourly forecast")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            d.hours48.forEach { h ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("%02d:00".format(h.time.hour), color = SOFT, fontSize = 11.sp)
                    Text(skyFor(h.code, h.day).emoji, fontSize = 20.sp)
                    Text("${h.temp}°", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("☂ ${h.pop}%", color = SOFT, fontSize = 10.sp)
                }
            }
        }
    }
    if ("vsyesterday" in parts) vsYesterday(w.temp, d.tempYesterdaySameHour)?.let { (words, change) ->
        Panel("🌡️ Today's temperature") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(words, color = TextPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(change, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    // The long list has the same days as the strip.
    if ("week" in parts && ("daily" !in parts || w.weekLong.isEmpty())) {
        Heading("7-day forecast")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            w.week.take(7).forEach { day ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(day.label, color = SOFT, fontSize = 11.sp, textAlign = TextAlign.Center)
                    Text(skyFor(day.code).emoji, fontSize = 20.sp)
                    Text("${day.hi}°", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("${day.lo}°", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }
    }
    if ("daily" in parts) {
        Heading("${w.weekLong.size}-day forecast")
        val yesterday = if (d.yesterdayHi != null && d.yesterdayLo != null) listOf(DayForecast("Yesterday", 0, d.yesterdayHi, d.yesterdayLo)) else emptyList()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (yesterday + w.weekLong).forEach { day ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(day.label, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (day.label != "Yesterday") {
                        Text(day.pop?.let { "☂ $it%" }.orEmpty(), color = SOFT, fontSize = 12.sp, modifier = Modifier.widthIn(min = 54.dp))
                        Text(skyFor(day.code).emoji, fontSize = 18.sp, modifier = Modifier.widthIn(min = 30.dp))
                    }
                    Text("${day.hi}°  ${day.lo}°", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if ("running" in parts && d.hours48.isNotEmpty()) {
        val next = d.hours48.take(3).map { it to runScore(it.temp, it.pop, d.windKmh, w.extras.aqi) }
        Panel("🏃 Running") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(runWords(next.first().second), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                next.forEach { (h, score) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(start = 10.dp)) {
                        Text(runEmoji(score), fontSize = 22.sp)
                        Text("%02d:00".format(h.time.hour), color = SOFT, fontSize = 10.sp)
                    }
                }
            }
        }
    }

    // Small tiles, two to a row: UV, humidity, wind, dew point, pressure, visibility.
    val tiles = buildList<Triple<String, String, String>> {
        if ("uv" in parts) d.uv?.let { add(Triple("☀️ UV index", "${uvWords(it)}${if (it == 0) "" else " ($it)"}", "Peak today: ${d.uvMax ?: it}")) }
        val dew = d.dew?.takeIf { "dew" in parts }
        val humidity = d.humidity?.takeIf { "humidity" in parts }
        if (humidity != null) add(Triple("💧 Humidity", humidityWords(humidity, d.humidityYesterday), "$humidity%" + (dew?.let { " · dew $it°" } ?: "")))
        if ("wind" in parts) d.windKmh?.let { add(Triple("🌬️ Wind", windWords(it), "$it km/h" + (d.windDeg?.let { deg -> " ${compass(deg)}" } ?: ""))) }
        if (humidity == null) dew?.let { add(Triple("🌡️ Dew point", dewWords(it), "$it°")) }
        if ("pressure" in parts) d.pressure?.let { add(Triple("⏱️ Pressure", pressureWords(d.pressureChange3h), "$it mb")) }
        if ("visibility" in parts) d.visibilityKm?.let { add(Triple("👁️ Visibility", visibilityWords(it), "%.1f km".format(java.util.Locale.US, it))) }
    }
    tiles.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (title, words, value) ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(FAINT).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(title, color = SOFT, fontSize = 12.sp)
                    Text(words, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(value, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (row.size == 1) Box(Modifier.weight(1f))
        }
    }

    val line = if ("sun" in parts) sunLine(now, d) else null
    val sun = "sun" in parts && (line != null || d.sunrise != null)
    val moonDeg = if ("moon" in parts) w.extras.moonDegrees ?: moonDegrees(now.toLocalDate()) else null
    if (sun || moonDeg != null) {
        Panel(if (!sun) "${moonEmoji(moonDeg!!)} Moon" else if (moonDeg == null) "🌅 Sun" else "🌅 Sun and moon") {
            if (sun) {
                line?.let { Text(it, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                val p = sunProgress(now, d)
                if (p != null) Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(FAINT)) {
                    Box(Modifier.fillMaxWidth(p).height(8.dp).background(Color(0xFFFBBF24)))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    d.sunrise?.let { Text("↑ %02d:%02d".format(it.hour, it.minute), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    d.sunset?.let { Text("↓ %02d:%02d".format(it.hour, it.minute), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (moonDeg != null) {
                Text((if (sun) "${moonEmoji(moonDeg)} " else "") + moonName(moonDeg), color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                val rise = w.extras.moonrise
                val set = w.extras.moonset
                if (rise != null || set != null) Text(
                    listOfNotNull(rise?.let { "↑ $it" }, set?.let { "↓ $it" }).joinToString("   "),
                    color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                ) else Text("Moonrise and moonset are not available right now.", color = SOFT, fontSize = 12.sp)
            }
        }
    }
    val air = "aqi" in parts
    val pollen = "pollen" in parts
    if (air || pollen) {
        Panel(if (!pollen) "🍃 Air quality" else if (!air) "🌿 Pollen" else "🍃 Air quality and pollen") {
            if (air) {
                val aqi = w.extras.aqi
                if (aqi == null) Text("Air quality is not available for your area right now.", color = SOFT, fontSize = 13.sp)
                else {
                    Text("${aqiWords(aqi)} ($aqi)", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(FAINT)) {
                        Box(Modifier.fillMaxWidth((aqi / 300f).coerceIn(0.03f, 1f)).height(8.dp).background(aqiColor(aqi)))
                    }
                }
            }
            if (pollen) {
                if (w.extras.pollen.isEmpty()) Text("Pollen is only measured in some regions (mostly Europe), nothing for your area.", color = SOFT, fontSize = 13.sp)
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    w.extras.pollen.forEach { p ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(p.name, color = SOFT, fontSize = 12.sp)
                            Text(p.level, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

private fun aqiColor(aqi: Int) = when {
    aqi <= 50 -> Color(0xFF4ADE80)
    aqi <= 100 -> Color(0xFFD9F04A)
    aqi <= 150 -> Color(0xFFFBBF24)
    aqi <= 200 -> Color(0xFFF97316)
    else -> Color(0xFFEF4444)
}

@Composable
private fun Panel(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(FAINT).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = SOFT, fontSize = 12.sp)
        content()
    }
}
