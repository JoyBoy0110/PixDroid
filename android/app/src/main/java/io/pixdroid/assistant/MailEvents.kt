package io.pixdroid.assistant

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.pixdroid.AppLog
import io.pixdroid.backend.config.ConfigApiClient
import io.pixdroid.prefs.PixPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.context.GlobalContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Cheap checks that decide whether a notification is worth sending to the model at all. */
object MailFilter {
    val MAIL_APPS = setOf(
        "com.google.android.gm", "com.samsung.android.email.provider", "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail", "ch.protonmail.android", "com.fsck.k9", "com.android.email",
        "me.bluemail.mail", "com.my.mail",
    )

    private val KEYWORDS = listOf(
        "ticket", "booking", "booked", "confirm", "reservation", "invitation", "invite", "appointment", "meeting",
        "flight", "boarding", "itinerary", "check-in", "order", "event", "rsvp", "seat",
        "כרטיס", "הזמנה", "אישור", "פגישה", "טיסה", "תור", "הזמנת", "הצגה", "מופע",
        "予約", "チケット", "確認",
    )

    private val DAY_WORDS = Regex(
        "tomorrow|today|monday|tuesday|wednesday|thursday|friday|saturday|sunday|\\d{1,2}[./]\\d{1,2}([./]\\d{2,4})?|" +
            "מחר|מחרתיים|היום|יום (ראשון|שני|שלישי|רביעי|חמישי|שישי|שבת)"
    )
    private val TIME_WORDS = Regex("\\b\\d{1,2}:\\d{2}\\b|\\b\\d{1,2}\\s?[ap]\\.?m\\b|\\bat \\d{1,2}\\b|בשעה")

    /** A day word together with a time of day ("meeting tomorrow at 5 pm") is an event even without a keyword. */
    fun hasDayAndTime(t: String): Boolean = DAY_WORDS.containsMatchIn(t) && TIME_WORDS.containsMatchIn(t)

    fun isCandidate(pkg: String, title: String, text: String): Boolean {
        if (pkg !in MAIL_APPS) return false
        val t = "$title $text".lowercase(Locale.ROOT)
        return t.length >= 12 && (KEYWORDS.any { it in t } || hasDayAndTime(t))
    }

    /** "2026-12-20T20:00" in the phone's time zone to epoch millis, or null. */
    fun parseLocal(s: String?): Long? = try {
        s?.takeIf { it.isNotBlank() }?.let {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { isLenient = false }.parse(it.take(16))?.time
        }
    } catch (_: Exception) { null }
}

/** Email notification → calendar event, with a confirmation notification. Fails quietly, never crashes. */
object MailEvents {
    private const val CHANNEL = "pix_mail_events"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seen = LinkedHashSet<String>()

    fun onNotification(context: Context, n: CapturedNotification) {
        val prefs = PixPrefs.from(context)
        if (!prefs.mailEvents || !MailFilter.isCandidate(n.packageName, n.title, n.text)) return
        val id = "${n.packageName}|${n.title}|${n.text}".hashCode().toString()
        synchronized(seen) {
            if (!seen.add(id)) return
            if (seen.size > 200) seen.remove(seen.first())
        }
        scope.launch {
            try { process(context.applicationContext, n) }
            catch (t: Throwable) { AppLog.add("mail", "failed: ${t.javaClass.simpleName}: ${t.message}") }
        }
    }

    /** Runs the whole pipeline on a made-up email, so the user can see it work (or why it does not). Returns a one-line result. */
    suspend fun test(context: Context): String {
        val n = CapturedNotification("test", System.currentTimeMillis(), "com.google.android.gm", "Gmail", "Test",
            "You need to come to a meeting with me tomorrow at 5 pm")
        return try { process(context.applicationContext, n) } catch (t: Throwable) { "failed: ${t.javaClass.simpleName}: ${t.message}" }
    }

    private suspend fun process(context: Context, n: CapturedNotification): String {
        val api: ConfigApiClient = GlobalContext.get().get()
        val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(Date())
        val ev: JsonObject = api.extractEvent("From: ${n.appLabel}\nSubject: ${n.title}\n${n.text}", now)
            ?: run { AppLog.add("mail", "not an event: \"${n.title.take(40)}\""); return "the model said this is not an event, or could not be reached (see Debug > Log)" }
        val title = ev["title"]?.jsonPrimitive?.content.orEmpty()
        val start = MailFilter.parseLocal(ev["start"]?.jsonPrimitive?.content)
            ?: run { AppLog.add("mail", "no usable start time for \"$title\""); return "no usable start time" }
        if (start < System.currentTimeMillis() - 3600_000L) { AppLog.add("mail", "\"$title\" is in the past, skipped"); return "\"$title\" is in the past" }
        val end = MailFilter.parseLocal(ev["end"]?.jsonPrimitive?.content)?.takeIf { it > start } ?: (start + 3600_000L)
        val allDay = ev["all_day"]?.jsonPrimitive?.content == "true"
        val location = ev["location"]?.jsonPrimitive?.content.orEmpty()

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            notify(context, "Event found: $title", "Open PixDroid and allow calendar access so I can add it.")
            AppLog.add("mail", "calendar permission missing for \"$title\"")
            return "calendar permission is missing"
        }
        val calId = PixPrefs.from(context).defaultCalendarId?.toLongOrNull() ?: firstWritableCalendar(context)
            ?: run { notify(context, "Event found: $title", "No calendar to add it to."); return "no writable calendar" }
        if (alreadyExists(context, calId, title, start)) { AppLog.add("mail", "\"$title\" already in the calendar"); return "\"$title\" is already in the calendar" }

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, title)
            if (allDay) {
                // All-day events are stored as UTC midnight, or they show one day early east of Greenwich.
                val (s, e) = io.pixdroid.assistant.actions.AllDayTime.range(start, null)
                put(CalendarContract.Events.DTSTART, s)
                put(CalendarContract.Events.DTEND, e)
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                put(CalendarContract.Events.ALL_DAY, 1)
            } else {
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, end)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            if (location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, location)
            val details = ev["details"]?.jsonPrimitive?.content.orEmpty()
            put(CalendarContract.Events.DESCRIPTION, (if (details.isBlank()) "" else details + "\n\n") + "Added by PixDroid from an email notification (${n.appLabel}).")
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        val whenText = SimpleDateFormat(if (allDay) "EEE d MMM" else "EEE d MMM, HH:mm", Locale.getDefault()).format(Date(start))
        AppLog.add("mail", "added \"$title\" $whenText uri=$uri")
        if (uri == null) { notify(context, "Event found: $title", "$whenText: the calendar refused it.", null); return "the calendar refused the event" }
        notify(context, "Added to calendar: $title", whenText + if (location.isNotBlank()) " · $location" else "", uri)
        return "added \"$title\", $whenText"
    }

    private fun firstWritableCalendar(context: Context): Long? =
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID),
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}",
            null, null
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun alreadyExists(context: Context, calId: Long, title: String, start: Long): Boolean =
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.CALENDAR_ID}=? AND ${CalendarContract.Events.TITLE}=? AND ${CalendarContract.Events.DTSTART}=?",
            arrayOf(calId.toString(), title, start.toString()), null
        )?.use { it.moveToFirst() } ?: false

    /** Tapping the notification opens the new event in the calendar app (PixDroid when there is none). */
    private fun notify(context: Context, title: String, text: String, event: android.net.Uri? = null) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Calendar additions", NotificationManager.IMPORTANCE_HIGH))
        val view = event?.let { android.content.Intent(android.content.Intent.ACTION_VIEW, it).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?.takeIf { it.resolveActivity(context.packageManager) != null }
        val launch = view ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pi = launch?.let {
            android.app.PendingIntent.getActivity(context, (title + text).hashCode(), it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(pi).setAutoCancel(true).build()
        nm.notify((title + text).hashCode(), n)
    }
}
