package io.pixdroid.prefs

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.CalendarContract
import androidx.core.content.edit

/** A tone/persona the assistant adopts. Built-ins ship with the app; custom ones are user-made. */
data class Personality(val id: String, val name: String, val text: String, val builtIn: Boolean = false)

/** A writable calendar on the device. */
data class DeviceCalendar(val id: String, val name: String, val account: String)

/**
 * User preferences that the agent's tools rely on (default calendar, preferred apps,
 * storage folder, wake-up names). Backed by SharedPreferences so non-UI code
 * (action handlers, services) can read them without DI.
 */
class PixPrefs private constructor(private val sp: SharedPreferences) {

    var defaultCalendarId: String?
        get() = sp.getString(KEY_CAL_ID, null)
        set(v) = sp.edit { if (v == null) remove(KEY_CAL_ID) else putString(KEY_CAL_ID, v) }

    var defaultCalendarName: String?
        get() = sp.getString(KEY_CAL_NAME, null)
        set(v) = sp.edit { if (v == null) remove(KEY_CAL_NAME) else putString(KEY_CAL_NAME, v) }

    /** Calendars the assistant may not read or change. Empty (and every new calendar) means allowed. */
    var blockedCalendarIds: Set<String>
        get() = sp.getStringSet("blocked_calendars", emptySet()).orEmpty()
        set(v) = sp.edit { putStringSet("blocked_calendars", v) }

    /** Names of the voice samples that are in Drive and no longer on this phone. */
    var driveSamples: Set<String>
        get() = sp.getStringSet("drive_samples", emptySet()).orEmpty()
        set(v) = sp.edit { putStringSet("drive_samples", v) }

    /** Save chats, memory and recordings to the account's Drive, or keep them on this phone only. */
    var saveToDrive: Boolean
        get() = sp.getBoolean("save_to_drive", false)
        set(v) = sp.edit { putBoolean("save_to_drive", v) }

    /** Newest mail (IMAP uid) already checked for events; 0 until the first scan sets the starting point. */
    var mailLastUid: Int
        get() = sp.getInt("mail_last_uid", 0)
        set(v) = sp.edit { putInt("mail_last_uid", v) }

    /** Watch email notifications and add tickets/invitations to the calendar (off until the user opts in). */
    var mailEvents: Boolean
        get() = sp.getBoolean("mail_events", false)
        set(v) = sp.edit { putBoolean("mail_events", v) }

    /** Word(s) said before the name, e.g. "hey" for "hey Pix". Blank means the name alone wakes it. */
    var wakePrefix: String
        get() = sp.getString("wake_prefix", "hey") ?: "hey"
        set(v) = sp.edit { putString("wake_prefix", v.trim()) }

    /** True once the first-run permissions screen has been shown. */
    var permissionsShown: Boolean
        get() = sp.getBoolean("permissions_shown", false)
        set(v) = sp.edit { putBoolean("permissions_shown", v) }

    /** True once the first-run model and storage setup was shown. Installs that already ran the permissions screen count as done. */
    var setupShown: Boolean
        get() = sp.getBoolean("setup_shown", permissionsShown)
        set(v) = sp.edit { putBoolean("setup_shown", v) }

    var alarmPackage: String?
        get() = sp.getString(KEY_ALARM_PKG, null)
        set(v) = sp.edit { if (v == null) remove(KEY_ALARM_PKG) else putString(KEY_ALARM_PKG, v) }

    var navigationPackage: String?
        get() = sp.getString(KEY_NAV_PKG, null)
        set(v) = sp.edit { if (v == null) remove(KEY_NAV_PKG) else putString(KEY_NAV_PKG, v) }

    var musicPackage: String?
        get() = sp.getString(KEY_MUSIC_PKG, null)
        set(v) = sp.edit { if (v == null) remove(KEY_MUSIC_PKG) else putString(KEY_MUSIC_PKG, v) }

    var mascotPalette: String
        get() = sp.getString("mascot_palette", "cyan") ?: "cyan"
        set(v) = sp.edit { putString("mascot_palette", v) }

    var mascotAccessory: String
        get() = sp.getString("mascot_accessory", "none") ?: "none"
        set(v) = sp.edit { putString("mascot_accessory", v) }

    var mascotBody: String
        get() = sp.getString("mascot_body", "pix") ?: "pix"
        set(v) = sp.edit { putString("mascot_body", v) }

    /** Launcher icon id (see AppIcons). */
    var appIcon: String
        get() = sp.getString("app_icon", "cyan") ?: "cyan"
        set(v) = sp.edit { putString("app_icon", v) }

    /** Puts the saved character style where every PixMascot reads it. */
    fun applyMascot() {
        io.pixdroid.core.ui.component.MascotStyleStore.current = io.pixdroid.core.ui.component.MascotStyle(
            mascotPalette, io.pixdroid.core.ui.component.MascotAccessory.fromId(mascotAccessory),
            io.pixdroid.core.ui.component.MascotBody.fromId(mascotBody),
        )
    }

    /** Package of the notes app that "add to my notes" opens; null = PixDroid's own notes (text files in the storage folder). */
    var notesPackage: String?
        get() = sp.getString("notes_pkg", null)
        set(v) = sp.edit { if (v == null) remove("notes_pkg") else putString("notes_pkg", v) }

    /** Persisted SAF tree URI of the folder for recordings and memory exports. */
    var storageTreeUri: String?
        get() = sp.getString(KEY_TREE_URI, null)
        set(v) = sp.edit { if (v == null) remove(KEY_TREE_URI) else putString(KEY_TREE_URI, v) }

    /** "system", "light" or "dark". */
    var themeMode: String
        get() = sp.getString(KEY_THEME_MODE, "dark") ?: "dark"
        set(v) { sp.edit { putString(KEY_THEME_MODE, v) }; applyTheme() }

    /** A preset id (cyan, purple...), "dynamic", or a custom "#RRGGBB". */
    var themeAccent: String
        get() = sp.getString(KEY_THEME_ACCENT, "cyan") ?: "cyan"
        set(v) { sp.edit { putString(KEY_THEME_ACCENT, v) }; applyTheme() }

    /** Overall look: classic, refined, glass or minimal. */
    var designStyle: String
        get() = sp.getString("design_style", "classic") ?: "classic"
        set(v) { sp.edit { putString("design_style", v) }; applyTheme() }

    /** Which cards the Brief page, the widget and the pop-up show. */
    var briefCards: Set<String>
        get() = sp.getString("brief_cards", null)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: io.pixdroid.brief.BRIEF_CARDS.map { it.first }.toSet()
        set(v) = sp.edit { putString("brief_cards", v.joinToString(",")) }

    /** Packages whose notifications the daily brief, its widgets and the recap leave out. */
    var briefIgnoredApps: Set<String>
        get() = sp.getStringSet("brief_ignored_apps", emptySet()).orEmpty()
        set(v) = sp.edit { putStringSet("brief_ignored_apps", v) }

    /** Which parts of the brief's weather card are switched on. */
    var briefWeatherParts: Set<String>
        get() = sp.getString("brief_weather_parts", null)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: io.pixdroid.brief.DEFAULT_WEATHER_PARTS
        set(v) = sp.edit { putString("brief_weather_parts", v.joinToString(",")) }

    /** Show the brief once a day, over whatever is open, when the phone is unlocked after [briefPopupTime]. */
    var briefPopupOn: Boolean
        get() = sp.getBoolean("brief_popup_on", false)
        set(v) = sp.edit { putBoolean("brief_popup_on", v) }

    var briefPopupTime: String
        get() = sp.getString("brief_popup_time", "08:00") ?: "08:00"
        set(v) = sp.edit { putString("brief_popup_time", v) }

    /** yyyy-MM-dd of the last pop-up, so it shows once per day. */
    var briefPopupDay: String
        get() = sp.getString("brief_popup_day", "") ?: ""
        set(v) = sp.edit { putString("brief_popup_day", v) }

    /** Pushes the saved theme to the live theme holder. */
    fun applyTheme() {
        val mode = when (themeMode) {
            "light" -> io.pixdroid.core.ui.theme.ThemeMode.LIGHT
            "system" -> io.pixdroid.core.ui.theme.ThemeMode.SYSTEM
            else -> io.pixdroid.core.ui.theme.ThemeMode.DARK
        }
        io.pixdroid.core.ui.theme.ThemeSettings.set(io.pixdroid.core.ui.theme.ThemeChoice(mode, themeAccent, io.pixdroid.core.ui.theme.DesignStyle.fromId(designStyle)))
    }

    var wakeEnabled: Boolean
        get() = sp.getBoolean(KEY_WAKE_ON, false)
        set(v) = sp.edit { putBoolean(KEY_WAKE_ON, v) }

    /** Test mode: the wake word without its notification, only while PixDroid is the digital assistant. */
    var wakeNoNotification: Boolean
        get() = sp.getBoolean("wake_no_notification", false)
        set(v) = sp.edit { putBoolean("wake_no_notification", v) }

    /**
     * "auto" or "offline": the silent offline model when it can be used, the phone recognizer only as a last resort.
     * An old saved "google" is read as "auto": that engine reopens the microphone in a loop whenever Google's
     * speech service drops the connection (error 11), which is the mic spam.
     */
    var wakeEngine: String
        get() = sp.getString(KEY_WAKE_ENGINE, "auto").let { if (it == "offline") "offline" else "auto" }
        set(v) = sp.edit { putString(KEY_WAKE_ENGINE, v) }

    /** Wake word listens "always" or only "screen" on (nothing listens while the phone is locked and dark). */
    var wakeWhen: String
        get() = sp.getString(KEY_WAKE_WHEN, "always").let { if (it == "screen") "screen" else "always" }
        set(v) = sp.edit { putString(KEY_WAKE_WHEN, v) }

    /** "chat" (a chat panel with a text box) or "character" (the glowing pixel character). */
    var overlayStyle: String
        get() = sp.getString(KEY_OVERLAY_STYLE, "chat").let { if (it == "character") "character" else "chat" }
        set(v) = sp.edit { putString(KEY_OVERLAY_STYLE, v) }

    /** How the reminder alert looks: "siri" (animated glowing edge) or "static" (one colour). */
    var reminderStyle: String
        get() = sp.getString(KEY_REMINDER_STYLE, "siri").let { if (it == "static") "static" else "siri" }
        set(v) = sp.edit { putString(KEY_REMINDER_STYLE, v) }

    /** Accent colour of the reminder alert (ARGB). Used as is for "static", as the button/title colour for "siri". */
    var reminderColor: Int
        get() = sp.getInt(KEY_REMINDER_COLOR, 0xFF4FD1E8.toInt())
        set(v) = sp.edit { putInt(KEY_REMINDER_COLOR, v) }

    /** Reminder alert sound: a content/media URI, or empty for the phone's default alarm sound. */
    var reminderSound: String
        get() = sp.getString(KEY_REMINDER_SOUND, "") ?: ""
        set(v) = sp.edit { putString(KEY_REMINDER_SOUND, v) }

    var reminderSoundName: String
        get() = sp.getString(KEY_REMINDER_SOUND_NAME, "") ?: ""
        set(v) = sp.edit { putString(KEY_REMINDER_SOUND_NAME, v) }

    /** "auto" (tap to talk in the chat panel, keep listening for the character), "tap" or "listen". */
    var overlayMic: String
        get() = sp.getString(KEY_OVERLAY_MIC, "auto").let { if (it == "tap" || it == "listen") it!! else "auto" }
        set(v) = sp.edit { putString(KEY_OVERLAY_MIC, v) }

    /** Replies are read aloud "voice" (only after you spoke), "always" or "never". */
    var overlaySpeak: String
        get() = sp.getString(KEY_OVERLAY_SPEAK, "voice").let { if (it == "always" || it == "never") it!! else "voice" }
        set(v) = sp.edit { putString(KEY_OVERLAY_SPEAK, v) }

    var wakeNames: List<String>
        get() = (sp.getString(KEY_WAKE_NAMES, null) ?: "pix")
            .split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = sp.edit {
            putString(KEY_WAKE_NAMES, v.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n"))
        }

    var wakeLanguage: String
        get() = sp.getString(KEY_WAKE_LANG, "en") ?: "en"
        set(v) = sp.edit { putString(KEY_WAKE_LANG, v) }

    var personalityId: String
        get() = sp.getString(KEY_PERSONA, BUILT_IN_PERSONALITIES.first().id) ?: BUILT_IN_PERSONALITIES.first().id
        set(v) = sp.edit { putString(KEY_PERSONA, v) }

    var customPersonalities: List<Personality>
        get() = try {
            val arr = org.json.JSONArray(sp.getString(KEY_CUSTOM_PERSONAS, "[]"))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Personality(o.getString("id"), o.getString("name"), o.getString("text"))
            }
        } catch (_: Exception) {
            emptyList()
        }
        set(v) = sp.edit {
            val arr = org.json.JSONArray()
            v.forEach { p ->
                arr.put(org.json.JSONObject().put("id", p.id).put("name", p.name).put("text", p.text))
            }
            putString(KEY_CUSTOM_PERSONAS, arr.toString())
        }

    /** The saved custom personalities as stored, for the Drive copy. */
    var customPersonalitiesJson: String
        get() = sp.getString(KEY_CUSTOM_PERSONAS, "").orEmpty()
        set(v) = sp.edit { putString(KEY_CUSTOM_PERSONAS, v) }

    fun allPersonalities(): List<Personality> = BUILT_IN_PERSONALITIES + customPersonalities

    /** Text sent with every message; empty for "no personality". */
    fun activePersonalityText(): String =
        allPersonalities().firstOrNull { it.id == personalityId }?.text.orEmpty()

    companion object {
        val BUILT_IN_PERSONALITIES = listOf(
            Personality(
                "pix", "Pix (default)",
                "You are Pix, a friendly pixel-block assistant. Upbeat, warm and brief. Short sentences, " +
                    "at most one emoji, no filler.",
                builtIn = true,
            ),
            Personality(
                "professional", "Professional",
                "Be concise, neutral and professional. No emoji and no small talk. Lead with the answer, " +
                    "then only the details that matter.",
                builtIn = true,
            ),
            Personality(
                "noc", "NOC engineer",
                "Be a blunt senior NOC/DevOps engineer. Terse and technical. Give exact commands and checks, " +
                    "name the likely root cause first, state assumptions, skip pleasantries.",
                builtIn = true,
            ),
        )

        private const val KEY_WAKE_LANG = "wake_language"
        private const val KEY_PERSONA = "personality_id"
        private const val KEY_CUSTOM_PERSONAS = "custom_personalities"
        private const val FILE = "pixdroid_prefs"
        private const val KEY_CAL_ID = "default_calendar_id"
        private const val KEY_CAL_NAME = "default_calendar_name"
        private const val KEY_ALARM_PKG = "alarm_package"
        private const val KEY_NAV_PKG = "navigation_package"
        private const val KEY_MUSIC_PKG = "music_package"
        private const val KEY_TREE_URI = "storage_tree_uri"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_ACCENT = "theme_accent"
        private const val KEY_WAKE_ON = "wake_enabled"
        private const val KEY_WAKE_ENGINE = "wake_engine"
        private const val KEY_WAKE_WHEN = "wake_when"
        private const val KEY_OVERLAY_STYLE = "overlay_style"
        private const val KEY_REMINDER_STYLE = "reminder_style"
        private const val KEY_REMINDER_COLOR = "reminder_color"
        private const val KEY_REMINDER_SOUND = "reminder_sound"
        private const val KEY_REMINDER_SOUND_NAME = "reminder_sound_name"
        private const val KEY_OVERLAY_MIC = "overlay_mic"
        private const val KEY_OVERLAY_SPEAK = "overlay_speak"
        private const val KEY_WAKE_NAMES = "wake_names"

        fun from(context: Context): PixPrefs =
            PixPrefs(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

        /** Calendars the user lets the assistant write to. Throws SecurityException without READ_CALENDAR. */
        fun writableCalendars(context: Context): List<DeviceCalendar> {
            val blocked = from(context).blockedCalendarIds
            return calendars(context, writableOnly = true).filter { it.id !in blocked }
        }

        /** Every calendar on the phone, including ones switched off for the assistant. */
        fun calendars(context: Context, writableOnly: Boolean = false): List<DeviceCalendar> {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
            )
            val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
            val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
            val out = mutableListOf<DeviceCalendar>()
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, projection,
                selection.takeIf { writableOnly }, args.takeIf { writableOnly }, null
            )?.use { c ->
                while (c.moveToNext()) {
                    out += DeviceCalendar(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "")
                }
            }
            return out
        }

        /**
         * Restricts [intent] to the user's preferred app if it is installed and can handle it;
         * otherwise leaves it untouched so the system chooser still works.
         */
        fun applyPreferredApp(context: Context, intent: Intent, pkg: String?) {
            if (pkg.isNullOrBlank()) return
            val probe = Intent(intent).setPackage(pkg)
            if (probe.resolveActivity(context.packageManager) != null) intent.setPackage(pkg)
        }
    }
}
