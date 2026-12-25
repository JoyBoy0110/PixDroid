package tools

import (
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// androidAction describes a single action available in the android tool.
type androidAction struct {
	Name     string
	Category string // "app", "ui", "intent", "alarm", "calendar", etc.
	Desc     string
	UIOnly   bool // restricted to non-main client types
	Params   []androidParam
}

// androidParam describes a parameter for an android action.
type androidParam struct {
	Name     string
	Type     string // "string", "number", "integer", "boolean", "object", "array"
	Desc     string
	Required bool
	Enum     []string
}

// allActions defines every action the android tool supports.
// Every action belongs to a category that can be toggled in the config.
var allActions = []androidAction{
	// ── App Management ──
	{Name: "search_apps", Category: "app", Desc: "Search installed apps by name or package name (requires query)", Params: []androidParam{
		{Name: "query", Type: "string", Desc: "Search query for app name or package name", Required: true},
	}},
	{Name: "app_info", Category: "app", Desc: "Get app details (requires package_name)", Params: []androidParam{
		{Name: "package_name", Type: "string", Desc: "Android package name", Required: true},
	}},
	{Name: "launch_app", Category: "app", Desc: "Launch an app (requires package_name)", Params: []androidParam{
		{Name: "package_name", Type: "string", Desc: "Android package name", Required: true},
	}},

	// ── UI Interaction (UIOnly) ──
	{Name: "screenshot", Category: "ui", Desc: "Capture a screenshot of the current screen (no params)", UIOnly: true},
	{Name: "read_screen", Category: "ui", Desc: "Read the visible text of the app currently on screen (for 'what is on my screen', summarize or translate this page). Works only while another app is in front; optional after_seconds (0-10) waits so the user can switch apps", Params: []androidParam{
		{Name: "after_seconds", Type: "integer", Desc: "Wait this many seconds before reading (0-10)"},
	}},
	{Name: "get_ui_tree", Category: "ui", Desc: "Get the accessibility UI tree (optional: resource_id, index, bounds_x/bounds_y, max_depth, max_nodes)", UIOnly: true, Params: []androidParam{
		{Name: "resource_id", Type: "string", Desc: "View resource ID to start UI tree from (e.g. com.example:id/button)"},
		{Name: "index", Type: "integer", Desc: "Which match to use when resource_id has multiple hits (default 0)"},
		{Name: "bounds_x", Type: "number", Desc: "X coordinate to find the containing node (alternative to resource_id)"},
		{Name: "bounds_y", Type: "number", Desc: "Y coordinate to find the containing node (alternative to resource_id)"},
		{Name: "max_depth", Type: "integer", Desc: "Maximum traversal depth (default 15)"},
		{Name: "max_nodes", Type: "integer", Desc: "Maximum number of nodes to output (default 300)"},
	}},
	{Name: "tap", Category: "ui", Desc: "Tap a screen coordinate (requires x, y)", UIOnly: true, Params: []androidParam{
		{Name: "x", Type: "number", Desc: "X coordinate", Required: true},
		{Name: "y", Type: "number", Desc: "Y coordinate", Required: true},
	}},
	{Name: "swipe", Category: "ui", Desc: "Swipe between coordinates (requires x, y, x2, y2; optional duration_ms)", UIOnly: true, Params: []androidParam{
		{Name: "x", Type: "number", Desc: "Start X coordinate", Required: true},
		{Name: "y", Type: "number", Desc: "Start Y coordinate", Required: true},
		{Name: "x2", Type: "number", Desc: "End X coordinate", Required: true},
		{Name: "y2", Type: "number", Desc: "End Y coordinate", Required: true},
		{Name: "duration_ms", Type: "integer", Desc: "Swipe duration in milliseconds (default 300)"},
	}},
	{Name: "text", Category: "ui", Desc: "Input text into the focused field (requires text)", UIOnly: true, Params: []androidParam{
		{Name: "text", Type: "string", Desc: "Text to input", Required: true},
	}},
	{Name: "keyevent", Category: "ui", Desc: "Press a key (requires key: back/home/recents)", UIOnly: true, Params: []androidParam{
		{Name: "key", Type: "string", Desc: "Key to press", Required: true, Enum: []string{"back", "home", "recents"}},
	}},

	// ── Intent ──
	{Name: "broadcast", Category: "intent", Desc: "Send a broadcast intent (requires intent_action; optional intent_extras)", Params: []androidParam{
		{Name: "intent_action", Type: "string", Desc: "Intent action string", Required: true},
		{Name: "intent_extras", Type: "object", Desc: "Extra key-value pairs for broadcast"},
	}},
	{Name: "intent", Category: "intent", Desc: "Start an activity via intent (requires intent_action; optional intent_data, intent_package, intent_type, intent_extras)", Params: []androidParam{
		{Name: "intent_action", Type: "string", Desc: "Intent action string", Required: true},
		{Name: "intent_data", Type: "string", Desc: "Intent data URI"},
		{Name: "intent_package", Type: "string", Desc: "Target package for intent"},
		{Name: "intent_type", Type: "string", Desc: "MIME type for intent"},
		{Name: "intent_extras", Type: "object", Desc: "Extra key-value pairs for intent"},
	}},

	// ── Alarm ──
	{Name: "set_alarm", Category: "alarm", Desc: "Set an alarm (requires hour, minute). Success means it is set: do not call show_alarms to verify", Params: []androidParam{
		{Name: "hour", Type: "integer", Desc: "Hour (0-23)", Required: true},
		{Name: "minute", Type: "integer", Desc: "Minute (0-59)", Required: true},
		{Name: "message", Type: "string", Desc: "Alarm label"},
		{Name: "days", Type: "string", Desc: "Repeating days as comma-separated (e.g. MO,TU,WE,TH,FR)"},
	}},
	{Name: "set_timer", Category: "alarm", Desc: "Set a countdown timer (requires duration_seconds)", Params: []androidParam{
		{Name: "duration_seconds", Type: "integer", Desc: "Timer length in seconds (1-86400)", Required: true},
		{Name: "message", Type: "string", Desc: "Timer label"},
	}},
	{Name: "set_reminder", Category: "alarm", Desc: "Set a reminder that shows a notification at a time (requires text and either time or in_minutes). Use for 'remind me ...'; success means it is set", Params: []androidParam{
		{Name: "text", Type: "string", Desc: "What to remind about, e.g. 'call mom'", Required: true},
		{Name: "time", Type: "string", Desc: "Local date and time, ISO 8601 without zone, e.g. 2026-12-17T17:00:00 (from the current time in the prompt)"},
		{Name: "in_minutes", Type: "integer", Desc: "Minutes from now, instead of time (e.g. 20)"},
		{Name: "repeat", Type: "string", Desc: "Repeat the reminder", Enum: []string{"none", "daily", "weekly", "weekdays"}},
	}},
	{Name: "list_reminders", Category: "alarm", Desc: "List the pending reminders with their ids"},
	{Name: "delete_reminder", Category: "alarm", Desc: "Delete a reminder by id or by words of its text", Params: []androidParam{
		{Name: "id", Type: "string", Desc: "Reminder id from list_reminders"},
		{Name: "match", Type: "string", Desc: "Words of the reminder text to delete (e.g. 'mom')"},
	}},
	{Name: "dismiss_alarm", Category: "alarm", Desc: "Dismiss a currently ringing alarm"},
	{Name: "show_alarms", Category: "alarm", Desc: "Open the clock app on the alarm list. ONLY when the user explicitly asks to see or edit their alarms; never to confirm an alarm you set"},

	// ── Calendar ──
	{Name: "create_event", Category: "calendar", Desc: "Create a calendar event (opens calendar app for confirmation)", Params: []androidParam{
		{Name: "title", Type: "string", Desc: "Event title", Required: true},
		{Name: "start_time", Type: "string", Desc: "Start time in ISO 8601 format (e.g. 2025-01-15T09:00:00)", Required: true},
		{Name: "end_time", Type: "string", Desc: "End time in ISO 8601 format. Only when known: given by the user or source, or a looked-up movie runtime. Never a guess: ask the user (default 1 hour, or an end time) when unknown"},
		{Name: "description", Type: "string", Desc: "Event description"},
		{Name: "location", Type: "string", Desc: "Event location"},
		{Name: "all_day", Type: "boolean", Desc: "All-day event flag"},
		{Name: "calendar", Type: "string", Desc: "Calendar name or ID, only when the user names one (see list_calendars)"},
		{Name: "repeat_days", Type: "string", Desc: "For an event every week on set days: send ONE create_event with repeat_days and repeat_until, never list the dates yourself; start_time and end_time are those of the first one. Weekdays, comma separated, e.g. MO,WE. Not for every other week: list those dates"},
		{Name: "repeat_until", Type: "string", Desc: "Last date of the repeat, inclusive, e.g. 2027-02-18"},
	}},
	{Name: "query_events", Category: "calendar", Desc: "Query calendar events in a date range", Params: []androidParam{
		{Name: "start_time", Type: "string", Desc: "Range start in ISO 8601 format", Required: true},
		{Name: "end_time", Type: "string", Desc: "Range end in ISO 8601 format", Required: true},
		{Name: "query", Type: "string", Desc: "Search keyword (optional)"},
	}},
	{Name: "update_event", Category: "calendar", Desc: "Update an existing calendar event", Params: []androidParam{
		{Name: "event_id", Type: "string", Desc: "Event ID to update", Required: true},
		{Name: "title", Type: "string", Desc: "New title"},
		{Name: "start_time", Type: "string", Desc: "New start time in ISO 8601"},
		{Name: "end_time", Type: "string", Desc: "New end time in ISO 8601"},
		{Name: "description", Type: "string", Desc: "New description"},
		{Name: "location", Type: "string", Desc: "New location"},
	}},
	{Name: "delete_event", Category: "calendar", Desc: "Delete a calendar event. Never delete and recreate to move events: use move_events", Params: []androidParam{
		{Name: "event_id", Type: "string", Desc: "Event ID to delete", Required: true},
	}},
	{Name: "move_events", Category: "calendar", Desc: "Move events to another calendar. Pass every event ID in one call", Params: []androidParam{
		{Name: "event_ids", Type: "string", Desc: "Comma-separated event IDs to move", Required: true},
		{Name: "calendar", Type: "string", Desc: "Calendar name or ID, only when the user names one (see list_calendars)", Required: true},
	}},
	{Name: "list_calendars", Category: "calendar", Desc: "List available calendar accounts"},
	{Name: "add_reminder", Category: "calendar", Desc: "Add a reminder to a calendar event", Params: []androidParam{
		{Name: "event_id", Type: "string", Desc: "Event ID", Required: true},
		{Name: "minutes", Type: "integer", Desc: "Minutes before event (e.g. 10, 30, 60)", Required: true},
	}},

	// ── Contacts ──
	{Name: "search_contacts", Category: "contacts", Desc: "Search contacts by name, phone number, or email", Params: []androidParam{
		{Name: "query", Type: "string", Desc: "Search query", Required: true},
	}},
	{Name: "get_contact_detail", Category: "contacts", Desc: "Get full details for a contact", Params: []androidParam{
		{Name: "contact_id", Type: "string", Desc: "Contact ID", Required: true},
	}},
	{Name: "add_contact", Category: "contacts", Desc: "Add a new contact (opens contacts app for confirmation)", Params: []androidParam{
		{Name: "name", Type: "string", Desc: "Contact name", Required: true},
		{Name: "phone", Type: "string", Desc: "Phone number"},
		{Name: "email", Type: "string", Desc: "Email address"},
	}},

	// ── Communication ──
	{Name: "dial", Category: "communication", Desc: "Open the dialer (does not call). Give phone_number, or contact_name to look the contact up on the phone", Params: []androidParam{
		{Name: "phone_number", Type: "string", Desc: "Phone number to dial"},
		{Name: "contact_name", Type: "string", Desc: "Name as saved in contacts, any language (e.g. dad or \u05d0\u05d1\u05d0)"},
	}},
	{Name: "call", Category: "communication", Desc: "Place a phone call immediately. Pass contact_name (as saved in contacts, any language, a partial name is fine) and the phone finds the number itself; pass phone_number only if you already have it. Never ask the user for a number before trying contact_name", Params: []androidParam{
		{Name: "phone_number", Type: "string", Desc: "Phone number to call"},
		{Name: "contact_name", Type: "string", Desc: "Name as saved in contacts, any language (e.g. dad or \u05d0\u05d1\u05d0)"},
	}},
	{Name: "compose_sms", Category: "communication", Desc: "Open SMS compose screen. Give phone_number, or contact_name to look the contact up on the phone", Params: []androidParam{
		{Name: "phone_number", Type: "string", Desc: "Recipient phone number"},
		{Name: "contact_name", Type: "string", Desc: "Name as saved in contacts"},
		{Name: "message", Type: "string", Desc: "Pre-filled message body"},
	}},
	{Name: "compose_email", Category: "communication", Desc: "Open email compose screen", Params: []androidParam{
		{Name: "to", Type: "string", Desc: "Recipient email address", Required: true},
		{Name: "subject", Type: "string", Desc: "Email subject"},
		{Name: "body", Type: "string", Desc: "Email body"},
		{Name: "send", Type: "boolean", Desc: "true to SEND it now from the user's linked account (opens the mail app and presses Send). Use when the user said to send. Without it the compose screen is only opened"},
		{Name: "account", Type: "string", Desc: "Optional: which linked account to send from, an address or Google/Microsoft"},
	}},
	{Name: "send_whatsapp", Category: "communication", Desc: "Send a WhatsApp message now: opens the chat and presses Send. Use when the user says to SEND a WhatsApp. Give phone_number, or contact_name to look the contact up on the phone", Params: []androidParam{
		{Name: "phone_number", Type: "string", Desc: "Recipient phone number"},
		{Name: "contact_name", Type: "string", Desc: "Name as saved in contacts, any language"},
		{Name: "message", Type: "string", Desc: "The message text", Required: true},
	}},

	// ── Media ──
	{Name: "media_play_pause", Category: "media", Desc: "Play, pause or toggle the current media. Use mode=play to resume/continue music, mode=pause to stop it. The result reports the final state; call this ONCE per request, never again to 'verify'", Params: []androidParam{
		{Name: "mode", Type: "string", Desc: "play (resume, no-op if already playing), pause, or toggle (default)", Enum: []string{"play", "pause", "toggle"}},
	}},
	{Name: "media_next", Category: "media", Desc: "Skip to next track"},
	{Name: "media_previous", Category: "media", Desc: "Skip to previous track"},
	{Name: "now_playing", Category: "media", Desc: "Get the song currently playing (title, artist, app, playing or paused). Needs notification access"},
	{Name: "play_music_search", Category: "media", Desc: "Search and play music", Params: []androidParam{
		{Name: "query", Type: "string", Desc: "Music search query (artist, song, album, etc.)", Required: true},
	}},

	// ── Navigation ──
	{Name: "navigate", Category: "navigation", Desc: "Start navigation to a destination", Params: []androidParam{
		{Name: "destination", Type: "string", Desc: "Destination address or place name", Required: true},
		{Name: "mode", Type: "string", Desc: "Travel mode", Enum: []string{"driving", "walking", "bicycling", "transit"}},
	}},
	{Name: "search_nearby", Category: "navigation", Desc: "Search for nearby places (e.g. restaurants, convenience stores)", Params: []androidParam{
		{Name: "query", Type: "string", Desc: "Search query (e.g. 'convenience store', 'restaurant')", Required: true},
	}},
	{Name: "show_map", Category: "navigation", Desc: "Show a location on the map", Params: []androidParam{
		{Name: "query", Type: "string", Desc: "Address or place name to show"},
		{Name: "latitude", Type: "number", Desc: "Latitude"},
		{Name: "longitude", Type: "number", Desc: "Longitude"},
	}},
	{Name: "get_current_location", Category: "navigation", Desc: "Get the device's current location (latitude, longitude, address)"},

	// ── Device Control ──
	{Name: "flashlight", Category: "device_control", Desc: "Turn the flashlight on or off", Params: []androidParam{
		{Name: "enabled", Type: "boolean", Desc: "true to turn on, false to turn off", Required: true},
	}},
	{Name: "set_volume", Category: "device_control", Desc: "Set the volume level for a specific audio stream", Params: []androidParam{
		{Name: "stream", Type: "string", Desc: "Audio stream type", Required: true, Enum: []string{"music", "ring", "notification", "alarm", "system"}},
		{Name: "level", Type: "integer", Desc: "Volume level (0 to max for the stream)", Required: true},
	}},
	{Name: "set_ringer_mode", Category: "device_control", Desc: "Set the ringer mode (normal, vibrate, or silent)", Params: []androidParam{
		{Name: "mode", Type: "string", Desc: "Ringer mode", Required: true, Enum: []string{"normal", "vibrate", "silent"}},
	}},
	{Name: "set_dnd", Category: "device_control", Desc: "Enable or disable Do Not Disturb mode", Params: []androidParam{
		{Name: "enabled", Type: "boolean", Desc: "true to enable DND, false to disable", Required: true},
	}},
	{Name: "set_brightness", Category: "device_control", Desc: "Set screen brightness", Params: []androidParam{
		{Name: "level", Type: "integer", Desc: "Brightness level (0-255)", Required: true},
		{Name: "auto", Type: "boolean", Desc: "Enable auto-brightness (overrides level if true)"},
	}},

	// ── Settings ──
	{Name: "open_settings", Category: "settings", Desc: "Open a specific Android settings page", Params: []androidParam{
		{Name: "section", Type: "string", Desc: "Settings section to open", Enum: []string{
			"main", "wifi", "bluetooth", "airplane", "display", "sound",
			"battery", "apps", "location", "security", "accessibility",
			"date_time", "language", "developer", "about", "notification",
			"mobile_data", "nfc", "privacy",
		}},
	}},

	// ── Web ──
	{Name: "open_url", Category: "web", Desc: "Open a URL in the browser", Params: []androidParam{
		{Name: "url", Type: "string", Desc: "URL to open", Required: true},
	}},
	{Name: "web_search", Category: "web", Desc: "Perform a web search", Params: []androidParam{
		{Name: "query", Type: "string", Desc: "Search query", Required: true},
	}},

	// ── Clipboard ──
	{Name: "clipboard_copy", Category: "clipboard", Desc: "Copy text to the clipboard", Params: []androidParam{
		{Name: "text", Type: "string", Desc: "Text to copy", Required: true},
	}},
	{Name: "clipboard_read", Category: "clipboard", Desc: "Read the current clipboard contents"},
	{Name: "add_note", Category: "clipboard", Desc: "Add a note in the user's notes app (chosen in Preferences, or PixDroid's own notes). Use when the user says to note, save or add something to their notes", Params: []androidParam{
		{Name: "text", Type: "string", Desc: "The note text", Required: true},
		{Name: "title", Type: "string", Desc: "Optional short title"},
	}},

	// ── Notifications ──
	{Name: "read_notifications", Category: "notifications", Desc: "Read recent notifications captured on the phone (optional: since_minutes, limit, app). Use it to summarize what the user missed", Params: []androidParam{
		{Name: "since_minutes", Type: "integer", Desc: "Only notifications from the last N minutes (default 720)"},
		{Name: "limit", Type: "integer", Desc: "Max notifications to return (default 50, max 100)"},
		{Name: "app", Type: "string", Desc: "Filter by app name or package name"},
	}},
}

// actionCategoryMap is a lookup table from action name to its category.
var actionCategoryMap map[string]string

// uiActionMap is a precomputed set of UI-only action names.
var uiActionMap map[string]bool

func init() {
	actionCategoryMap = make(map[string]string, len(allActions))
	uiActionMap = make(map[string]bool)
	for _, a := range allActions {
		actionCategoryMap[a.Name] = a.Category
		if a.UIOnly {
			uiActionMap[a.Name] = true
		}
	}
}

// actionCategory returns the category of an action, or "" for core actions.
func actionCategory(action string) string {
	return actionCategoryMap[action]
}

// enabledActions filters allActions by config and clientType.
func enabledActions(cfg config.AndroidToolsConfig, clientType string) []androidAction {
	out := make([]androidAction, 0, len(allActions))
	for _, a := range allActions {
		// Filter by client type (hide UI actions in chat mode)
		if clientType == "main" && a.UIOnly {
			continue
		}
		// Filter by category config
		if !isCategoryEnabled(cfg, a.Category) {
			continue
		}
		// Filter by individual action toggle
		if isActionDisabledByConfig(cfg, a.Name) {
			continue
		}
		out = append(out, a)
	}
	return out
}

// isActionDisabledByConfig checks if a specific action is disabled via the Actions struct.
func isActionDisabledByConfig(cfg config.AndroidToolsConfig, action string) bool {
	switch action {
	// App
	case "search_apps":
		return !cfg.App.Actions.SearchApps
	case "app_info":
		return !cfg.App.Actions.AppInfo
	case "launch_app":
		return !cfg.App.Actions.LaunchApp
	// UI
	case "screenshot":
		return !cfg.UI.Actions.Screenshot
	case "read_screen":
		return !cfg.UI.Actions.ReadScreen
	case "get_ui_tree":
		return !cfg.UI.Actions.GetUITree
	case "tap":
		return !cfg.UI.Actions.Tap
	case "swipe":
		return !cfg.UI.Actions.Swipe
	case "text":
		return !cfg.UI.Actions.Text
	case "keyevent":
		return !cfg.UI.Actions.KeyEvent
	// Intent
	case "broadcast":
		return !cfg.Intent.Actions.Broadcast
	case "intent":
		return !cfg.Intent.Actions.Intent
	// Alarm
	case "set_alarm":
		return !cfg.Alarm.Actions.SetAlarm
	case "set_timer":
		return !cfg.Alarm.Actions.SetTimer
	case "set_reminder":
		return !cfg.Alarm.Actions.SetReminder
	case "list_reminders":
		return !cfg.Alarm.Actions.ListReminders
	case "delete_reminder":
		return !cfg.Alarm.Actions.DeleteReminder
	case "dismiss_alarm":
		return !cfg.Alarm.Actions.DismissAlarm
	case "show_alarms":
		return !cfg.Alarm.Actions.ShowAlarms
	// Calendar
	case "create_event":
		return !cfg.Calendar.Actions.CreateEvent
	case "query_events":
		return !cfg.Calendar.Actions.QueryEvents
	case "update_event":
		return !cfg.Calendar.Actions.UpdateEvent
	case "delete_event":
		return !cfg.Calendar.Actions.DeleteEvent
	case "move_events":
		return !cfg.Calendar.Actions.MoveEvents
	case "list_calendars":
		return !cfg.Calendar.Actions.ListCalendars
	case "add_reminder":
		return !cfg.Calendar.Actions.AddReminder
	// Contacts
	case "search_contacts":
		return !cfg.Contacts.Actions.SearchContacts
	case "get_contact_detail":
		return !cfg.Contacts.Actions.GetContactDetail
	case "add_contact":
		return !cfg.Contacts.Actions.AddContact
	// Communication
	case "dial":
		return !cfg.Communication.Actions.Dial
	case "call":
		return !cfg.Communication.Actions.Call
	case "compose_sms":
		return !cfg.Communication.Actions.ComposeSMS
	case "compose_email":
		return !cfg.Communication.Actions.ComposeEmail
	case "send_whatsapp":
		return !cfg.Communication.Actions.SendWhatsApp
	// Media
	case "media_play_pause":
		return !cfg.Media.Actions.PlayPause
	case "media_next":
		return !cfg.Media.Actions.Next
	case "media_previous":
		return !cfg.Media.Actions.Previous
	case "play_music_search":
		return !cfg.Media.Actions.PlayMusicSearch
	case "now_playing":
		return !cfg.Media.Actions.NowPlaying
	// Navigation
	case "navigate":
		return !cfg.Navigation.Actions.Navigate
	case "search_nearby":
		return !cfg.Navigation.Actions.SearchNearby
	case "show_map":
		return !cfg.Navigation.Actions.ShowMap
	case "get_current_location":
		return !cfg.Navigation.Actions.GetCurrentLocation
	// Device Control
	case "flashlight":
		return !cfg.DeviceControl.Actions.Flashlight
	case "set_volume":
		return !cfg.DeviceControl.Actions.SetVolume
	case "set_ringer_mode":
		return !cfg.DeviceControl.Actions.SetRingerMode
	case "set_dnd":
		return !cfg.DeviceControl.Actions.SetDND
	case "set_brightness":
		return !cfg.DeviceControl.Actions.SetBrightness
	// Settings
	case "open_settings":
		return !cfg.Settings.Actions.OpenSettings
	// Web
	case "open_url":
		return !cfg.Web.Actions.OpenURL
	case "web_search":
		return !cfg.Web.Actions.WebSearch
	// Clipboard
	case "clipboard_copy":
		return !cfg.Clipboard.Actions.ClipboardCopy
	case "clipboard_read":
		return !cfg.Clipboard.Actions.ClipboardRead
	case "add_note":
		return !cfg.Clipboard.Actions.AddNote
	// Notifications
	case "read_notifications":
		return !cfg.Notifications.Actions.ReadNotifications
	default:
		return false // unknown actions are not disabled
	}
}

// isCategoryEnabled checks if a given category is enabled in the config.
func isCategoryEnabled(cfg config.AndroidToolsConfig, category string) bool {
	switch category {
	case "app":
		return cfg.App.Enabled
	case "ui":
		return cfg.UI.Enabled
	case "intent":
		return cfg.Intent.Enabled
	case "alarm":
		return cfg.Alarm.Enabled
	case "calendar":
		return cfg.Calendar.Enabled
	case "contacts":
		return cfg.Contacts.Enabled
	case "communication":
		return cfg.Communication.Enabled
	case "media":
		return cfg.Media.Enabled
	case "navigation":
		return cfg.Navigation.Enabled
	case "device_control":
		return cfg.DeviceControl.Enabled
	case "settings":
		return cfg.Settings.Enabled
	case "web":
		return cfg.Web.Enabled
	case "clipboard":
		return cfg.Clipboard.Enabled
	case "notifications":
		return cfg.Notifications.Enabled
	default:
		return false
	}
}

// buildDescription generates the tool description string from enabled actions.
func buildDescription(actions []androidAction) string {
	var b strings.Builder
	b.WriteString("Control the Android device. Available actions:\n")
	for _, a := range actions {
		b.WriteString("- ")
		b.WriteString(a.Name)
		b.WriteString(": ")
		b.WriteString(a.Desc)
		b.WriteString("\n")
	}
	return b.String()
}

// buildParameters generates the JSON Schema parameters from enabled actions.
func buildParameters(actions []androidAction) map[string]interface{} {
	// Collect action names for the enum
	names := make([]string, 0, len(actions))
	for _, a := range actions {
		names = append(names, a.Name)
	}

	// Collect all unique parameters across enabled actions.
	// When the same parameter name appears in multiple actions, merge their
	// descriptions so the LLM sees all usages (e.g. "query" used by several actions).
	props := map[string]interface{}{
		"action": map[string]interface{}{
			"type":        "string",
			"enum":        names,
			"description": "The device action to perform",
		},
	}

	type paramMeta struct {
		Type  string
		Descs []string
		Enum  []string
	}
	seen := map[string]*paramMeta{}
	for _, a := range actions {
		for _, p := range a.Params {
			if m, ok := seen[p.Name]; ok {
				// Append description if it differs from existing ones
				dup := false
				for _, d := range m.Descs {
					if d == p.Desc {
						dup = true
						break
					}
				}
				if !dup {
					m.Descs = append(m.Descs, p.Desc)
				}
				continue
			}
			seen[p.Name] = &paramMeta{
				Type:  p.Type,
				Descs: []string{p.Desc},
				Enum:  p.Enum,
			}
		}
	}
	for name, m := range seen {
		desc := strings.Join(m.Descs, "; ")
		prop := map[string]interface{}{
			"type":        m.Type,
			"description": desc,
		}
		if len(m.Enum) > 0 {
			prop["enum"] = m.Enum
		}
		props[name] = prop
	}

	if len(actions) >= 2 {
		props["action"].(map[string]interface{})["enum"] = append(names, stepsAction)
		props["steps"] = map[string]interface{}{
			"type":  "array",
			"items": map[string]interface{}{"type": "object"},
			"description": "With action=steps: every change of the task, in order, each an object with its own action and parameters, " +
				`e.g. [{"action":"delete_event","event_id":"5"}]. Use this whenever 2 or more actions are known`,
		}
		props["last"] = map[string]interface{}{
			"type":        "boolean",
			"description": "With action=steps: true when nothing else is left to do after these steps",
		}
	}

	return map[string]interface{}{
		"type":       "object",
		"properties": props,
		"required":   []string{"action"},
	}
}
