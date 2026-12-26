package io.pixdroid.brief

import kotlinx.coroutines.flow.first
import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import io.pixdroid.AppLog
import io.pixdroid.assistant.NotificationStore
import io.pixdroid.assistant.actions.AllDayTime
import io.pixdroid.core.data.local.dao.MessageDao
import io.pixdroid.core.domain.model.Conversation
import io.pixdroid.reminders.Reminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.context.GlobalContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale

data class BriefEvent(val time: String, val title: String, val allDay: Boolean)

/** The app that armed the next alarm. Android reports alarms from any app, not only the Clock. */
data class AlarmSource(val app: String, val packageName: String, val isClock: Boolean)

/** Everything the Brief screen and the home screen widget show, gathered on the phone. */
data class Brief(
    val now: LocalDateTime,
    val part: Part,
    val weather: WeatherBrief?,
    val weatherNote: String?,
    val scheduleTitle: String,
    val events: List<BriefEvent>,
    val calendarAllowed: Boolean,
    val alarm: Pair<String, String>?,
    val reminders: List<Pair<String, String>>,
    val notifications: String,
    val notificationCount: Int,
    val recap: String?,
    val recapAt: Long?,
    val cards: Set<String> = BRIEF_CARDS.map { it.first }.toSet(),
    /** Which parts of the weather card are switched on (see WEATHER_PARTS). */
    val weatherParts: Set<String> = DEFAULT_WEATHER_PARTS,
    val alarmFrom: AlarmSource? = null,
)

/** Events still ahead: all of tomorrow's, or today's that have not started yet. */
fun Brief.upcoming(): List<BriefEvent> =
    if (scheduleTitle == "Tomorrow") events else events.filter { it.allDay || it.time >= "%02d:%02d".format(now.hour, now.minute) }

/** The sentence under the greeting, from what the brief already holds. */
fun Brief.summary(): String {
    val out = ArrayList<String>()
    if ("weather" in cards) weather?.let { out += "${skyFor(it.code, it.day).text}, ${it.temp}°." }
    if ("schedule" in cards && calendarAllowed) {
        val next = upcoming()
        val day = scheduleTitle.lowercase()
        val left = if (scheduleTitle == "Today") "left today" else day
        val first = next.firstOrNull { !it.allDay }?.let { ", the first at ${it.time}" }.orEmpty()
        out += when (next.size) {
            0 -> "Nothing ${if (scheduleTitle == "Today") "left today" else "planned $day"}."
            1 -> "One thing $left${first.replace("the first ", "")}."
            else -> "${next.size} things $left$first."
        }
    }
    if ("alarm" in cards && (part == Part.EVENING || part == Part.NIGHT)) alarm?.let {
        val other = alarmFrom?.takeUnless { from -> from.isClock }
        out += if (other == null) "Your alarm is set for ${it.first}." else "${other.app} has an alarm at ${it.first}."
    }
    return out.joinToString(" ").ifEmpty { subtitleFor(part) }
}

/** The cards a person can switch on or off, in page order. */
val BRIEF_CARDS = listOf(
    "weather" to "Weather", "schedule" to "Schedule", "alarm" to "Next alarm", "reminders" to "Reminders",
    "notifications" to "Notifications", "quick" to "Quick actions", "recap" to "Recap",
)

object BriefRepository {
    private const val PREFS = "pix_brief"
    // Longer than the widgets' 30-minute update, so most updates reuse it.
    private const val CACHE_MS = 55 * 60_000L
    // Raise when the forecast request asks for more fields, so an older saved answer is not reused.
    private const val FORECAST_VERSION = 2

    suspend fun load(context: Context, forceWeather: Boolean = false): Brief = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val now = LocalDateTime.now()
        val part = partOf(now.hour)
        val tomorrow = now.hour >= 21
        val prefs = io.pixdroid.prefs.PixPrefs.from(app)
        val parts = prefs.briefWeatherParts
        val (weather, note) = weatherFor(app, now, forceWeather, parts)
        val calOk = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val showDayOffset = if (tomorrow) 1 else 0
        val events = if (calOk) runCatching { events(app, showDayOffset) }.getOrDefault(emptyList()) else emptyList()
        val nowMs = System.currentTimeMillis()
        val next = runCatching { (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).nextAlarmClock }.getOrNull()
        val alarm = next?.let { alarmLabel(it.triggerTime, nowMs) }
        val alarmFrom = next?.showIntent?.creatorPackage?.let { alarmSource(app, it) }
        val reminders = runCatching {
            Reminders.all(app).filter { it.at > nowMs }.sortedBy { it.at }.take(3).map { r ->
                val (t, d) = alarmLabel(r.at, nowMs)
                r.text to "$d $t"
            }
        }.getOrDefault(emptyList())
        val ignored = prefs.briefIgnoredApps
        val recent = NotificationStore.snapshot().filter { it.timeMs >= nowMs - 12 * 3600_000L && it.packageName !in ignored }
        val counts = recent.groupingBy { it.appLabel }.eachCount()
        val msg = runCatching { latestBrief(GlobalContext.get().get<MessageDao>().getRecentMessages(Conversation.DAILY_REVIEW_ID, BRIEF_SEARCH).first()) }.getOrNull()
        Brief(
            now, part, weather, note, if (tomorrow) "Tomorrow" else "Today", events, calOk, alarm, reminders,
            notificationSummary(counts), recent.size, msg?.content?.let { io.pixdroid.feature.chat.component.stripCalendarCard(it) }, msg?.timestamp,
            prefs.briefCards, parts, alarmFrom,
        )
    }

    /** A clock app is one that can set alarms when asked. */
    private fun alarmSource(context: Context, pkg: String): AlarmSource? = runCatching {
        val pm = context.packageManager
        val label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        val isClock = pm.queryIntentActivities(Intent(AlarmClock.ACTION_SET_ALARM).setPackage(pkg), 0).isNotEmpty()
        AlarmSource(label, pkg, isClock)
    }.getOrNull()

    // ── Calendar ───────────────────────────────────────────────────────────
    private fun events(context: Context, dayOffset: Int): List<BriefEvent> {
        val start = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, dayOffset); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = start + 24 * 3600_000L
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, start); android.content.ContentUris.appendId(it, end)
        }.build()
        val out = ArrayList<Triple<Long, Boolean, String>>()
        context.contentResolver.query(
            uri,
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.CALENDAR_ID),
            null, null, CalendarContract.Instances.BEGIN + " ASC"
        )?.use { c ->
            val blocked = io.pixdroid.prefs.PixPrefs.from(context).blockedCalendarIds
            val copies = io.pixdroid.assistant.actions.HolidayCopies()
            while (c.moveToNext()) {
                if (c.getString(4) in blocked) continue
                val allDay = c.getInt(3) == 1
                val b = c.getLong(1)
                val e = c.getLong(2)
                if (allDay && !AllDayTime.overlapsLocalDates(b, e, start, end)) continue
                if (copies.isCopy(c.getString(0).orEmpty(), b, e, allDay, c.getString(4).orEmpty())) continue
                out += Triple(if (allDay) Long.MIN_VALUE else b, allDay, c.getString(0).orEmpty().ifBlank { "(no title)" })
            }
        }
        val zone = ZoneId.systemDefault()
        return out.sortedBy { it.first }.take(6).map { (b, ad, t) ->
            val time = if (ad) "All day" else Instant.ofEpochMilli(b).atZone(zone).let { "%02d:%02d".format(it.hour, it.minute) }
            BriefEvent(time, t, ad)
        }
    }

    // ── Weather (Open-Meteo, no key) ───────────────────────────────────────
    // Locked: several widgets load at once, and only the first should ask the network.
    @Synchronized
    private fun weatherFor(context: Context, now: LocalDateTime, force: Boolean, parts: Set<String>): Pair<WeatherBrief?, String?> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val loc = lastLocation(context)
        val lat = loc?.latitude ?: sp.getString("lat", null)?.toDoubleOrNull()
        val lon = loc?.longitude ?: sp.getString("lon", null)?.toDoubleOrNull()
        if (lat == null || lon == null) return null to "Allow location to see the weather."
        sp.edit().putString("lat", lat.toString()).putString("lon", lon.toString()).apply()
        val ll = "%.2f,%.2f".format(Locale.US, lat, lon)
        // The place name is looked up again only after moving.
        val saved = sp.getString("place", null).takeIf { sp.getString("place_ll", "") == ll }
        val found = saved ?: if (loc != null) placeName(context, lat, lon) else null
        if (found != null && saved == null) sp.edit().putString("place", found).putString("place_ll", ll).apply()
        val place = found ?: sp.getString("place", null) ?: "Your location"
        val cached = sp.getString("json", null)?.takeIf { sp.getInt("json_v", 0) == FORECAST_VERSION }
        val at = sp.getLong("json_at", 0L)
        val near = sp.getString("json_ll", "") == ll
        if (!force && cached != null && near && System.currentTimeMillis() - at < CACHE_MS) {
            parseWeather(cached, place, now)?.let { return withExtras(it, lat, lon, parts, now) to null }
        }
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,pressure_msl,wind_speed_10m,wind_direction_10m" +
            "&hourly=temperature_2m,precipitation_probability,weather_code,relative_humidity_2m,dew_point_2m,pressure_msl,visibility,uv_index,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max" +
            "&timezone=auto&past_days=1&forecast_days=16"
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 6000; readTimeout = 8000 }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val w = parseWeather(body, place, now)
            if (w != null) sp.edit().putString("json", body).putLong("json_at", System.currentTimeMillis())
                .putInt("json_v", FORECAST_VERSION).putString("json_ll", ll).apply()
            (w?.let { withExtras(it, lat, lon, parts, now) }) to if (w == null) "The weather service sent something unexpected." else null
        } catch (t: Throwable) {
            AppLog.add("brief", "weather failed: ${t.javaClass.simpleName}")
            (cached?.let { parseWeather(it, place, now) }) to "Weather is offline right now."
        }
    }

    // ── Air quality, pollen and moon: two small extra services, asked only when a part needs them ──
    private val extraCache = HashMap<String, Pair<Long, String>>()

    private fun fetchText(key: String, url: String, headers: Map<String, String> = emptyMap()): String? {
        synchronized(extraCache) { extraCache[key]?.let { if (System.currentTimeMillis() - it.first < CACHE_MS) return it.second } }
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000; readTimeout = 7000; headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            synchronized(extraCache) { extraCache[key] = System.currentTimeMillis() to body }
            body
        } catch (t: Throwable) {
            AppLog.add("brief", "weather extra failed: ${t.javaClass.simpleName}")
            null
        }
    }

    private fun withExtras(w: WeatherBrief, lat: Double, lon: Double, parts: Set<String>, now: LocalDateTime): WeatherBrief {
        var ex = WeatherExtras()
        val needAir = "aqi" in parts || "pollen" in parts || "running" in parts
        if (needAir) {
            val pollen = if ("pollen" in parts) ",alder_pollen,birch_pollen,olive_pollen,grass_pollen,mugwort_pollen,ragweed_pollen" else ""
            fetchText("air:%.2f,%.2f".format(Locale.US, lat, lon),
                "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$lat&longitude=$lon&current=us_aqi$pollen&timezone=auto")
                ?.let { ex = ex.plus(parseAir(it)) }
        }
        if ("moon" in parts) {
            val offset = java.time.ZoneId.systemDefault().rules.getOffset(java.time.Instant.now()).id.let { if (it == "Z") "+00:00" else it }
            fetchText("moon:%.2f,%.2f:".format(Locale.US, lat, lon) + now.toLocalDate(),
                "https://api.met.no/weatherapi/sunrise/3.0/moon?lat=${"%.4f".format(Locale.US, lat)}&lon=${"%.4f".format(Locale.US, lon)}&date=${now.toLocalDate()}&offset=${java.net.URLEncoder.encode(offset, "UTF-8")}",
                mapOf("User-Agent" to "PixDroid github.com/PixonLabs/PixDroid"))
                ?.let { ex = ex.plus(parseMoon(it)) }
        }
        return w.copy(extras = ex)
    }

    @Suppress("MissingPermission")
    private fun lastLocation(context: Context): Location? {
        val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    @Suppress("DEPRECATION")
    private fun placeName(context: Context, lat: Double, lon: Double): String? = runCatching {
        Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
    }.getOrNull()
}
