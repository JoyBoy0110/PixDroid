package io.pixdroid.assistant.actions

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.DatabaseUtils
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import io.pixdroid.CalendarPickerActivity
import io.pixdroid.core.data.remote.dto.ToolRequest
import io.pixdroid.core.data.remote.dto.ToolResponse
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

private const val MAX_EVENTS = 100
private const val MAX_DESCRIPTION = 150

internal fun shortDescription(text: String?): String =
    text.orEmpty().replace(Regex("\\s+"), " ").trim().let {
        if (it.length <= MAX_DESCRIPTION) it else it.take(MAX_DESCRIPTION) + "…"
    }

private const val BLOCKED = "The user switched this calendar off for the assistant (Preferences, Calendar)."

class CalendarActionHandler : ActionHandler {
    override val supportedActions = setOf(
        "create_event", "query_events", "update_event",
        "delete_event", "move_events", "list_calendars", "add_reminder"
    )

    override fun requiredPermissions(action: String): List<PermissionRequirement> = when (action) {
        "query_events", "list_calendars" ->
            listOf(PermissionRequirement.Runtime(Manifest.permission.READ_CALENDAR, "Calendar read access"))
        "create_event", "update_event", "delete_event", "move_events", "add_reminder" ->
            listOf(
                PermissionRequirement.Runtime(Manifest.permission.READ_CALENDAR, "Calendar read access"),
                PermissionRequirement.Runtime(Manifest.permission.WRITE_CALENDAR, "Calendar write access")
            )
        else -> emptyList()
    }

    private fun isoFormat(): SimpleDateFormat =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getDefault()
        }

    override suspend fun handle(request: ToolRequest, context: Context): ToolResponse {
        // A calendar the user switched off is out of reach for every change.
        val eventId = request.stringParam("event_id")?.toLongOrNull()
        if (eventId != null && calendarOf(context, eventId) in io.pixdroid.prefs.PixPrefs.from(context).blockedCalendarIds) {
            return ToolResponse(request.requestId, false, error = BLOCKED)
        }

        // New events go to the calendar the user named, else the default, else the picker.
        val resolvedRequest = if (request.action == "create_event") {
            val writable = try {
                io.pixdroid.prefs.PixPrefs.writableCalendars(context)
            } catch (_: SecurityException) {
                return ToolResponse(request.requestId, false, error = "Calendar permission not granted.")
            }
            val named = request.stringParam("calendar")
            val calendarId = if (named != null) {
                findCalendar(writable, named)?.id
                    ?: return ToolResponse(request.requestId, false, error = noSuchCalendar(named, writable))
            } else {
                val preferred = listOfNotNull(
                    request.stringParam("calendar_id"),
                    io.pixdroid.prefs.PixPrefs.from(context).defaultCalendarId,
                ).firstOrNull { id -> writable.any { it.id == id } }
                preferred ?: pickCalendar(context)?.first
                    ?: return ToolResponse(
                        request.requestId, false,
                        error = "Calendar selection cancelled or no writable calendar found. " +
                            "Check that calendar permission is granted and a calendar account is set up."
                    )
            }
            request.withParam("calendar_id", calendarId)
        } else {
            request
        }

        return when (resolvedRequest.action) {
            "create_event" -> handleCreateEvent(resolvedRequest, context)
            "query_events" -> handleQueryEvents(resolvedRequest, context)
            "update_event" -> handleUpdateEvent(resolvedRequest, context)
            "delete_event" -> handleDeleteEvent(resolvedRequest, context)
            "move_events" -> handleMoveEvents(resolvedRequest, context)
            "list_calendars" -> handleListCalendars(resolvedRequest, context)
            "add_reminder" -> handleAddReminder(resolvedRequest, context)
            else -> ToolResponse(resolvedRequest.requestId, false, error = "Unknown calendar action")
        }
    }

    private suspend fun pickCalendar(context: Context): Pair<String, String>? {
        return withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine { cont ->
                val unregistered = AtomicBoolean(false)
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        if (!unregistered.compareAndSet(false, true)) return
                        context.unregisterReceiver(this)
                        val cancelled = intent.getBooleanExtra(CalendarPickerActivity.EXTRA_CANCELLED, false)
                        if (cancelled) {
                            if (cont.isActive) cont.resume(null)
                        } else {
                            val id = intent.getStringExtra(CalendarPickerActivity.EXTRA_CALENDAR_ID).orEmpty()
                            val name = intent.getStringExtra(CalendarPickerActivity.EXTRA_CALENDAR_NAME).orEmpty()
                            if (cont.isActive) cont.resume(id to name)
                        }
                    }
                }

                val filter = IntentFilter(CalendarPickerActivity.ACTION_RESULT)
                ContextCompat.registerReceiver(
                    context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
                )

                cont.invokeOnCancellation {
                    if (unregistered.compareAndSet(false, true)) {
                        try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
                    }
                }

                try {
                    context.startActivity(CalendarPickerActivity.intent(context))
                } catch (e: Exception) {
                    if (unregistered.compareAndSet(false, true)) {
                        try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
                    }
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun ToolRequest.withParam(key: String, value: String): ToolRequest {
        val currentParams = params ?: JsonObject(emptyMap())
        val newParams = JsonObject(currentParams + (key to JsonPrimitive(value)))
        return ToolRequest(requestId = requestId, action = action, params = newParams)
    }

    private fun handleCreateEvent(request: ToolRequest, context: Context): ToolResponse {
        val title = request.stringParam("title")
            ?: return ToolResponse(request.requestId, false, error = "title required")
        val startTimeStr = request.stringParam("start_time")
            ?: return ToolResponse(request.requestId, false, error = "start_time required")

        val fmt = isoFormat()
        val startMillis = try { fmt.parse(startTimeStr)?.time ?: 0L } catch (e: Exception) {
            return ToolResponse(request.requestId, false, error = "Invalid start_time format: ${e.message}")
        }

        val endMillis = request.stringParam("end_time")?.let {
            try { fmt.parse(it)?.time } catch (_: Exception) { null }
        } ?: (startMillis + 3600_000L) // default 1 hour

        val calendarId = request.stringParam("calendar_id")?.toLongOrNull()
            ?: return ToolResponse(request.requestId, false, error = "No calendar found. Please add a Google account first.")

        // All-day events are stored in UTC (see AllDayTime); anything else keeps the phone's time zone.
        val allDay = request.boolParam("all_day") == true
        val (dtStart, dtEnd) = if (allDay) AllDayTime.range(startMillis, endMillis) else startMillis to endMillis

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.DTSTART, dtStart)
            put(CalendarContract.Events.DTEND, dtEnd)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else TimeZone.getDefault().id)
            request.stringParam("description")?.let {
                put(CalendarContract.Events.DESCRIPTION, it)
            }
            request.stringParam("location")?.let {
                put(CalendarContract.Events.EVENT_LOCATION, it)
            }
            request.boolParam("all_day")?.let {
                if (it) put(CalendarContract.Events.ALL_DAY, 1)
            }
        }

        return try {
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            val eventId = uri?.lastPathSegment
            ToolResponse(request.requestId, true, result = "Event created: $title (ID: $eventId)")
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted. Please grant WRITE_CALENDAR permission.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to create event: ${e.message}")
        }
    }

    private fun findCalendar(list: List<io.pixdroid.prefs.DeviceCalendar>, named: String) =
        list.firstOrNull { it.id == named.trim() }
            ?: list.filter { it.name.equals(named.trim(), ignoreCase = true) }.singleOrNull()

    private fun noSuchCalendar(named: String, list: List<io.pixdroid.prefs.DeviceCalendar>) =
        "No single writable calendar called \"$named\". Nothing was changed. Use one of these IDs: " +
            list.joinToString { "${it.id} = ${it.name} (${it.account})" }

    private fun calendarOf(context: Context, eventId: Long): String? = try {
        context.contentResolver.query(
            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
            arrayOf(CalendarContract.Events.CALENDAR_ID), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: SecurityException) {
        null // the action itself reports the missing permission
    }

    private fun isAllDay(context: Context, eventId: Long?): Boolean = eventId != null && try {
        context.contentResolver.query(
            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
            arrayOf(CalendarContract.Events.ALL_DAY), null, null, null
        )?.use { it.moveToFirst() && it.getInt(0) == 1 } == true
    } catch (_: SecurityException) {
        false
    }

    /** Copies each event to the target calendar and deletes the original only after the copy exists. */
    private fun handleMoveEvents(request: ToolRequest, context: Context): ToolResponse {
        val ids = request.stringParam("event_ids")?.split(",")?.mapNotNull { it.trim().toLongOrNull() }?.distinct()
        if (ids.isNullOrEmpty()) return ToolResponse(request.requestId, false, error = "event_ids required")
        val named = request.stringParam("calendar")
            ?: return ToolResponse(request.requestId, false, error = "calendar required")

        return try {
            val writable = io.pixdroid.prefs.PixPrefs.writableCalendars(context)
            val target = findCalendar(writable, named)
                ?: return ToolResponse(request.requestId, false, error = noSuchCalendar(named, writable))
            val problems = ids.mapNotNull { id ->
                val why = try { moveEvent(context, id, target.id) } catch (e: Exception) { e.message ?: "failed" }
                why?.let { "$id: $it" }
            }
            val moved = ids.size - problems.size
            val summary = "Moved $moved of ${ids.size} events to ${target.name}." +
                if (problems.isEmpty()) "" else "\nNot moved (left where they were): " + problems.joinToString("; ")
            ToolResponse(request.requestId, moved > 0, result = summary, error = summary.takeIf { moved == 0 })
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted.")
        }
    }

    /** Returns null when the event is now on [targetId], otherwise why it was left alone. */
    private fun moveEvent(context: Context, id: Long, targetId: String): String? {
        val resolver = context.contentResolver
        val events = CalendarContract.Events.CONTENT_URI
        val original = ContentUris.withAppendedId(events, id)
        val columns = arrayOf(
            CalendarContract.Events.CALENDAR_ID, CalendarContract.Events.TITLE, CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION, CalendarContract.Events.RRULE, CalendarContract.Events.RDATE,
            CalendarContract.Events.EXRULE, CalendarContract.Events.EXDATE, CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.EVENT_TIMEZONE, CalendarContract.Events.EVENT_END_TIMEZONE,
            CalendarContract.Events.AVAILABILITY, CalendarContract.Events.ACCESS_LEVEL,
            CalendarContract.Events.ORIGINAL_ID,
        )
        val values = ContentValues()
        resolver.query(original, columns, "${CalendarContract.Events.DELETED} = 0", null, null)?.use {
            if (it.moveToFirst()) DatabaseUtils.cursorRowToContentValues(it, values)
        }
        val source = values.getAsString(CalendarContract.Events.CALENDAR_ID) ?: return "not found"
        if (source == targetId) return null
        if (source in io.pixdroid.prefs.PixPrefs.from(context).blockedCalendarIds) return BLOCKED
        // A copy would lose guests and hand-edited occurrences, so those stay.
        fun count(uri: android.net.Uri, where: String) =
            resolver.query(uri, arrayOf("_id"), where, arrayOf(id.toString()), null)?.use { it.count } ?: 0
        if (values.getAsString(CalendarContract.Events.ORIGINAL_ID) != null ||
            count(events, "${CalendarContract.Events.ORIGINAL_ID} = ?") > 0
        ) return "part of an edited repeating series"
        if (count(CalendarContract.Attendees.CONTENT_URI, "${CalendarContract.Attendees.EVENT_ID} = ?") > 1) {
            return "has guests"
        }

        values.remove(CalendarContract.Events.ORIGINAL_ID)
        values.keySet().filter { values.get(it) == null }.forEach { values.remove(it) }
        values.put(CalendarContract.Events.CALENDAR_ID, targetId)
        val copy = resolver.insert(events, values) ?: return "the target calendar refused it"

        resolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.MINUTES, CalendarContract.Reminders.METHOD),
            "${CalendarContract.Reminders.EVENT_ID} = ?", arrayOf(id.toString()), null
        )?.use {
            while (it.moveToNext()) {
                resolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, ContentUris.parseId(copy))
                    put(CalendarContract.Reminders.MINUTES, it.getInt(0))
                    put(CalendarContract.Reminders.METHOD, it.getInt(1))
                })
            }
        }
        if (resolver.delete(original, null, null) == 0) {
            resolver.delete(copy, null, null) // no duplicates
            return "the original could not be removed"
        }
        return null
    }

    private fun handleQueryEvents(request: ToolRequest, context: Context): ToolResponse {
        val startTimeStr = request.stringParam("start_time")
            ?: return ToolResponse(request.requestId, false, error = "start_time required")
        val endTimeStr = request.stringParam("end_time")
            ?: return ToolResponse(request.requestId, false, error = "end_time required")

        val fmt = isoFormat()
        val startMillis = try { fmt.parse(startTimeStr)?.time ?: 0L } catch (e: Exception) {
            return ToolResponse(request.requestId, false, error = "Invalid start_time: ${e.message}")
        }
        val endMillis = try { fmt.parse(endTimeStr)?.time ?: 0L } catch (e: Exception) {
            return ToolResponse(request.requestId, false, error = "Invalid end_time: ${e.message}")
        }

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME
        )

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(startMillis.toString())
            .appendPath(endMillis.toString())
            .build()

        val query = request.stringParam("query")
        val selection = if (query != null) "${CalendarContract.Instances.TITLE} LIKE ?" else null
        val selectionArgs = if (query != null) arrayOf("%$query%") else null

        return try {
            val cursor = context.contentResolver.query(uri, projection, selection, selectionArgs, "${CalendarContract.Instances.BEGIN} ASC")
            val blocks = mutableListOf<String>()
            val blocked = io.pixdroid.prefs.PixPrefs.from(context).blockedCalendarIds
            val copies = HolidayCopies()
            cursor?.use {
                while (it.moveToNext()) {
                    if (it.getString(7) in blocked) continue
                    val eventId = it.getLong(0)
                    val title = it.getString(1) ?: "(no title)"
                    val begin = it.getLong(2)
                    val end = it.getLong(3)
                    val location = it.getString(4) ?: ""
                    // Meeting invites carry pages of dial-in text; the model needs a glimpse, on one line.
                    val description = shortDescription(it.getString(5))
                    val allDay = it.getInt(6) == 1
                    // All-day events live in UTC; drop the ones that only touch the range by the time-zone offset.
                    if (allDay && !AllDayTime.overlapsLocalDates(begin, end, startMillis, endMillis)) continue

                    if (copies.isCopy(title, begin, end, allDay, it.getString(7).orEmpty())) continue

                    val calendarName = it.getString(8).orEmpty()
                    blocks += buildString {
                        appendLine("---")
                        appendLine("ID: $eventId")
                        appendLine("Title: $title")
                        if (calendarName.isNotEmpty()) appendLine("Calendar: $calendarName")
                        // All-day events are stored as UTC midnight to midnight; read them in UTC so a
                        // one-day event stays on its date instead of showing as 02:00 to 02:00.
                        val shown = if (allDay) isoFormat().apply { timeZone = TimeZone.getTimeZone("UTC") } else fmt
                        appendLine("Start: ${shown.format(begin)}")
                        appendLine("End: ${shown.format(end)}")
                        if (allDay) appendLine("All day: true")
                        if (location.isNotEmpty()) appendLine("Location: $location")
                        if (description.isNotEmpty()) appendLine("Description: $description")
                    }
                }
            }
            val events = "Events found: ${blocks.size}\n" + blocks.take(MAX_EVENTS).joinToString("") +
                if (blocks.size > MAX_EVENTS) "Only the first $MAX_EVENTS are listed; ask for a shorter range.\n" else ""
            ToolResponse(request.requestId, true, result = events)
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted. Please grant READ_CALENDAR permission.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to query events: ${e.message}")
        }
    }

    private fun handleUpdateEvent(request: ToolRequest, context: Context): ToolResponse {
        val eventId = request.stringParam("event_id")
            ?: return ToolResponse(request.requestId, false, error = "event_id required")

        val fmt = isoFormat()
        val values = ContentValues()
        request.stringParam("title")?.let {
            values.put(CalendarContract.Events.TITLE, it)
        }
        request.stringParam("description")?.let {
            values.put(CalendarContract.Events.DESCRIPTION, it)
        }
        request.stringParam("location")?.let {
            values.put(CalendarContract.Events.EVENT_LOCATION, it)
        }
        val start = request.stringParam("start_time")?.let { try { fmt.parse(it)?.time } catch (_: Exception) { null } }
        val end = request.stringParam("end_time")?.let { try { fmt.parse(it)?.time } catch (_: Exception) { null } }
        // All-day events are stored as UTC dates, so a new local time would shift them by a day.
        val allDay = (start != null || end != null) && isAllDay(context, eventId.toLongOrNull())
        start?.let { values.put(CalendarContract.Events.DTSTART, if (allDay) AllDayTime.utcMidnightOfLocalDate(it) else it) }
        end?.let {
            val day = if (allDay) AllDayTime.utcMidnightOfLocalDate(it) else it
            // The end of an all-day event is exclusive: "ends on the 5th" is midnight after it.
            val startDay = values.getAsLong(CalendarContract.Events.DTSTART)
            values.put(CalendarContract.Events.DTEND, if (allDay && startDay != null && day <= startDay) startDay + 24 * 3600_000L else day)
        }

        if (values.size() == 0) {
            return ToolResponse(request.requestId, false, error = "No fields to update")
        }

        return try {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId.toLong())
            val rows = context.contentResolver.update(uri, values, null, null)
            if (rows == 0) ToolResponse(request.requestId, false, error = "No event with ID $eventId; nothing was changed.")
            else ToolResponse(request.requestId, true, result = "Updated $rows event(s)")
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted. Please grant WRITE_CALENDAR permission.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to update event: ${e.message}")
        }
    }

    private fun handleDeleteEvent(request: ToolRequest, context: Context): ToolResponse {
        val eventId = request.stringParam("event_id")
            ?: return ToolResponse(request.requestId, false, error = "event_id required")

        return try {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId.toLong())
            val rows = context.contentResolver.delete(uri, null, null)
            if (rows == 0) ToolResponse(request.requestId, false, error = "No event with ID $eventId; nothing was deleted.")
            else ToolResponse(request.requestId, true, result = "Deleted $rows event(s)")
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted. Please grant WRITE_CALENDAR permission.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to delete event: ${e.message}")
        }
    }

    private fun handleListCalendars(request: ToolRequest, context: Context): ToolResponse {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_COLOR
        )

        return try {
            val cursor = context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, projection, null, null, null
            )
            val blocked = io.pixdroid.prefs.PixPrefs.from(context).blockedCalendarIds
            var shown = 0
            val entries = buildString {
                cursor?.use {
                    while (it.moveToNext()) {
                        if (it.getString(0) in blocked) continue
                        shown++
                        appendLine("---")
                        appendLine("ID: ${it.getLong(0)}")
                        appendLine("Name: ${it.getString(1)}")
                        appendLine("Account: ${it.getString(2)} (${it.getString(3)})")
                    }
                }
            }
            ToolResponse(request.requestId, true, result = "Calendars found: $shown\n$entries")
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted. Please grant READ_CALENDAR permission.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to list calendars: ${e.message}")
        }
    }

    private fun handleAddReminder(request: ToolRequest, context: Context): ToolResponse {
        val eventId = request.stringParam("event_id")
            ?: return ToolResponse(request.requestId, false, error = "event_id required")
        val minutes = request.intParam("minutes")
            ?: return ToolResponse(request.requestId, false, error = "minutes required")

        val values = ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, eventId.toLong())
            put(CalendarContract.Reminders.MINUTES, minutes)
            put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
        }

        return try {
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, values)
            ToolResponse(request.requestId, true, result = "Reminder added: $minutes minutes before event")
        } catch (e: SecurityException) {
            ToolResponse(request.requestId, false, error = "Calendar permission not granted. Please grant WRITE_CALENDAR permission.")
        } catch (e: Exception) {
            ToolResponse(request.requestId, false, error = "Failed to add reminder: ${e.message}")
        }
    }
}
