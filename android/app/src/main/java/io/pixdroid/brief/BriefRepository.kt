package io.pixdroid.brief

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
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
)

/** The cards a person can switch on or off, in page order. */
val BRIEF_CARDS = listOf(
    "weather" to "Weather", "schedule" to "Schedule", "alarm" to "Next alarm", "reminders" to "Reminders",
    "notifications" to "Notifications", "quick" to "Quick actions", "recap" to "Recap",
)

object BriefRepository {
    private const val PREFS = "pix_brief"
    private const val CACHE_MS = 30 * 60_000L

    suspend fun load(context: Context, forceWeather: Boolean = false): Brief = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val now = LocalDateTime.now()
        val part = partOf(now.hour)
        val tomorrow = now.hour >= 21
        val (weather, note) = weatherFor(app, now, forceWeather)
        val calOk = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val showDayOffset = if (tomorrow) 1 else 0
        val events = if (calOk) runCatching { events(app, showDayOffset) }.getOrDefault(emptyList()) else emptyList()
        val nowMs = System.currentTimeMillis()
        val alarm = runCatching {
            (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).nextAlarmClock?.triggerTime?.let { alarmLabel(it, nowMs) }
        }.getOrNull()
        val reminders = runCatching {
            Reminders.all(app).filter { it.at > nowMs }.sortedBy { it.at }.take(3).map { r ->
                val (t, d) = alarmLabel(r.at, nowMs)
                r.text to "$d $t"
            }
        }.getOrDefault(emptyList())
        val recent = NotificationStore.snapshot().filter { it.timeMs >= nowMs - 12 * 3600_000L }
        val counts = recent.groupingBy { it.appLabel }.eachCount()
        val msg = runCatching { GlobalContext.get().get<MessageDao>().latestAgentMessageOnce(Conversation.DAILY_REVIEW_ID) }.getOrNull()
        Brief(
            now, part, weather, note, if (tomorrow) "Tomorrow" else "Today", events, calOk, alarm, reminders,
            notificationSummary(counts), recent.size, msg?.content, msg?.timestamp,
            io.pixdroid.prefs.PixPrefs.from(app).briefCards,
        )
    }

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
            arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY),
            null, null, CalendarContract.Instances.BEGIN + " ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val allDay = c.getInt(3) == 1
                val b = c.getLong(1)
                val e = c.getLong(2)
                if (allDay && !AllDayTime.overlapsLocalDates(b, e, start, end)) continue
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
    private fun weatherFor(context: Context, now: LocalDateTime, force: Boolean): Pair<WeatherBrief?, String?> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val loc = lastLocation(context)
        val lat = loc?.latitude ?: sp.getString("lat", null)?.toDoubleOrNull()
        val lon = loc?.longitude ?: sp.getString("lon", null)?.toDoubleOrNull()
        if (lat == null || lon == null) return null to "Allow location to see the weather."
        sp.edit().putString("lat", lat.toString()).putString("lon", lon.toString()).apply()
        val place = (if (loc != null) placeName(context, lat, lon) else null) ?: sp.getString("place", null) ?: "Your location"
        sp.edit().putString("place", place).apply()

        val cached = sp.getString("json", null)
        val at = sp.getLong("json_at", 0L)
        val near = sp.getString("json_ll", "") == "%.2f,%.2f".format(Locale.US, lat, lon)
        if (!force && cached != null && near && System.currentTimeMillis() - at < CACHE_MS) {
            parseWeather(cached, place, now)?.let { return it to null }
        }
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day&hourly=precipitation_probability,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=7"
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 6000; readTimeout = 8000 }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val w = parseWeather(body, place, now)
            if (w != null) sp.edit().putString("json", body).putLong("json_at", System.currentTimeMillis())
                .putString("json_ll", "%.2f,%.2f".format(Locale.US, lat, lon)).apply()
            w to if (w == null) "The weather service sent something unexpected." else null
        } catch (t: Throwable) {
            AppLog.add("brief", "weather failed: ${t.javaClass.simpleName}")
            (cached?.let { parseWeather(it, place, now) }) to "Weather is offline right now."
        }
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
