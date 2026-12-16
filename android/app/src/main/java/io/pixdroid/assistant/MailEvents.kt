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

    fun isCandidate(pkg: String, title: String, text: String): Boolean {
        if (pkg !in MAIL_APPS) return false
        val t = "$title $text".lowercase(Locale.ROOT)
        return t.length >= 20 && KEYWORDS.any { it in t }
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

    private suspend fun process(context: Context, n: CapturedNotification) {
        val api: ConfigApiClient = GlobalContext.get().get()
        val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).format(Date())
        val ev: JsonObject = api.extractEvent("From: ${n.appLabel}\nSubject: ${n.title}\n${n.text}", now)
            ?: run { AppLog.add("mail", "not an event: \"${n.title.take(40)}\""); return }
        val title = ev["title"]?.jsonPrimitive?.content.orEmpty()
        val start = MailFilter.parseLocal(ev["start"]?.jsonPrimitive?.content)
            ?: run { AppLog.add("mail", "no usable start time for \"$title\""); return }
        if (start < System.currentTimeMillis() - 3600_000L) { AppLog.add("mail", "\"$title\" is in the past, skipped"); return }
        val end = MailFilter.parseLocal(ev["end"]?.jsonPrimitive?.content)?.takeIf { it > start } ?: (start + 3600_000L)
        val allDay = ev["all_day"]?.jsonPrimitive?.content == "true"
        val location = ev["location"]?.jsonPrimitive?.content.orEmpty()

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            notify(context, "Event found: $title", "Open PixDroid and allow calendar access so I can add it.")
            AppLog.add("mail", "calendar permission missing for \"$title\"")
            return
        }
        val calId = PixPrefs.from(context).defaultCalendarId?.toLongOrNull() ?: firstWritableCalendar(context)
            ?: run { notify(context, "Event found: $title", "No calendar to add it to."); return }
        if (alreadyExists(context, calId, title, start)) { AppLog.add("mail", "\"$title\" already in the calendar"); return }

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, if (allDay) start + 86_400_000L else end)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            if (allDay) put(CalendarContract.Events.ALL_DAY, 1)
            if (location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, location)
            put(CalendarContract.Events.DESCRIPTION, "Added by PixDroid from an email notification (${n.appLabel}).")
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        val whenText = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(start))
        AppLog.add("mail", "added \"$title\" $whenText uri=$uri")
        notify(context, "Added to calendar: $title", whenText + if (location.isNotBlank()) " · $location" else "")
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

    private fun notify(context: Context, title: String, text: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Calendar additions", NotificationManager.IMPORTANCE_DEFAULT))
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pi = launch?.let {
            android.app.PendingIntent.getActivity(context, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE)
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(pi).setAutoCancel(true).build()
        nm.notify((title + text).hashCode(), n)
    }
}
