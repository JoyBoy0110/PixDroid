package config

import (
	"slices"
	"strings"
)

// ConfigVersion is the current config schema version.
// Increment this when adding new fields that must appear in existing config files.
const ConfigVersion = 16

// migrateConfig runs version-based migrations on cfg.
// Returns true if migrations were applied and config should be re-saved.
func migrateConfig(cfg *Config) bool {
	if cfg.Version >= ConfigVersion {
		return false
	}

	migrations := []func(*Config){
		migrateV0ToV1,
		migrateV1ToV2,
		migrateV2ToV3,
		migrateV3ToV4,
		migrateV4ToV5,
		migrateV5ToV6,
		migrateV6ToV7,
		migrateV7ToV8,
		migrateV8ToV9,
		migrateV9ToV10,
		migrateV10ToV11,
		migrateV11ToV12,
		migrateV12ToV13,
		migrateV13ToV14,
		migrateV14ToV15,
		migrateV15ToV16,
	}

	for i := cfg.Version; i < ConfigVersion && i < len(migrations); i++ {
		migrations[i](cfg)
	}

	cfg.Version = ConfigVersion
	return true
}

func migrateV0ToV1(cfg *Config) {
	// queue_messages: Go zero value (false) is the correct default.
	// Version bump + re-save writes the new field into config.json.
}

func migrateV1ToV2(cfg *Config) {
	cfg.Agents.Defaults.ShowErrors = true
	cfg.Agents.Defaults.ShowWarnings = true
}

func migrateV2ToV3(cfg *Config) {
	// Start from defaults (all actions enabled, privacy categories off).
	def := DefaultAndroidToolsConfig()
	// Preserve the existing Enabled flag.
	def.Enabled = cfg.Tools.Android.Enabled

	// Convert old DisabledActions to individual action bools.
	disabled := make(map[string]bool, len(cfg.Tools.Android.DisabledActions))
	for _, d := range cfg.Tools.Android.DisabledActions {
		disabled[d] = true
	}
	if len(disabled) > 0 {
		disableActions(&def, disabled)
	}
	def.DisabledActions = nil

	cfg.Tools.Android = def
}

func migrateV3ToV4(cfg *Config) {
	// Add App/UI/Intent category toggles for core actions.
	// Version bump + re-save writes the new fields into config.json.
	def := DefaultAndroidToolsConfig()
	cfg.Tools.Android.App = def.App
	cfg.Tools.Android.UI = def.UI
	cfg.Tools.Android.Intent = def.Intent
}

func migrateV4ToV5(cfg *Config) {
	// Daily review: off by default, 08:00.
	cfg.DailyReview = DailyReviewConfig{Enabled: false, Time: "08:00"}
}

func migrateV10ToV11(cfg *Config) {
	if cfg.LLM.RetrySlowAfter == 0 {
		cfg.LLM.RetrySlowAfter = 10
	}
}

func migrateV9ToV10(cfg *Config) {
	cfg.FastActions = true
}

func migrateV8ToV9(cfg *Config) {
	// New screen-reading action is on by default.
	cfg.Tools.Android.UI.Actions.ReadScreen = true
}

func migrateV7ToV8(cfg *Config) {
	// Debug log is on by default; it never leaves the device unless shared.
	cfg.DebugLog = true
}

func migrateV6ToV7(cfg *Config) {
	// Daily review sections and length: calendar, notifications, memory and weather in normal length.
	if cfg.DailyReview.Sections == "" {
		cfg.DailyReview.Sections = "calendar,notifications,memory,weather"
	}
	if cfg.DailyReview.Length == "" {
		cfg.DailyReview.Length = "normal"
	}
}

func migrateV5ToV6(cfg *Config) {
	// Now-playing action is new; enable it.
	cfg.Tools.Android.Media.Actions.NowPlaying = true
}

// disableActions sets action fields to false for any action name present in disabled.
func disableActions(cfg *AndroidToolsConfig, disabled map[string]bool) {
	// Alarm
	if disabled["set_alarm"] {
		cfg.Alarm.Actions.SetAlarm = false
	}
	if disabled["set_timer"] {
		cfg.Alarm.Actions.SetTimer = false
	}
	if disabled["dismiss_alarm"] {
		cfg.Alarm.Actions.DismissAlarm = false
	}
	if disabled["show_alarms"] {
		cfg.Alarm.Actions.ShowAlarms = false
	}
	// Calendar
	if disabled["create_event"] {
		cfg.Calendar.Actions.CreateEvent = false
	}
	if disabled["query_events"] {
		cfg.Calendar.Actions.QueryEvents = false
	}
	if disabled["update_event"] {
		cfg.Calendar.Actions.UpdateEvent = false
	}
	if disabled["delete_event"] {
		cfg.Calendar.Actions.DeleteEvent = false
	}
	if disabled["list_calendars"] {
		cfg.Calendar.Actions.ListCalendars = false
	}
	if disabled["add_reminder"] {
		cfg.Calendar.Actions.AddReminder = false
	}
	// Contacts
	if disabled["search_contacts"] {
		cfg.Contacts.Actions.SearchContacts = false
	}
	if disabled["get_contact_detail"] {
		cfg.Contacts.Actions.GetContactDetail = false
	}
	if disabled["add_contact"] {
		cfg.Contacts.Actions.AddContact = false
	}
	// Communication
	if disabled["dial"] {
		cfg.Communication.Actions.Dial = false
	}
	if disabled["call"] {
		cfg.Communication.Actions.Call = false
	}
	if disabled["compose_sms"] {
		cfg.Communication.Actions.ComposeSMS = false
	}
	if disabled["compose_email"] {
		cfg.Communication.Actions.ComposeEmail = false
	}
	// Media
	if disabled["media_play_pause"] {
		cfg.Media.Actions.PlayPause = false
	}
	if disabled["media_next"] {
		cfg.Media.Actions.Next = false
	}
	if disabled["media_previous"] {
		cfg.Media.Actions.Previous = false
	}
	if disabled["now_playing"] {
		cfg.Media.Actions.NowPlaying = false
	}
	if disabled["play_music_search"] {
		cfg.Media.Actions.PlayMusicSearch = false
	}
	// Navigation
	if disabled["navigate"] {
		cfg.Navigation.Actions.Navigate = false
	}
	if disabled["search_nearby"] {
		cfg.Navigation.Actions.SearchNearby = false
	}
	if disabled["show_map"] {
		cfg.Navigation.Actions.ShowMap = false
	}
	if disabled["get_current_location"] {
		cfg.Navigation.Actions.GetCurrentLocation = false
	}
	// Device Control
	if disabled["flashlight"] {
		cfg.DeviceControl.Actions.Flashlight = false
	}
	if disabled["set_volume"] {
		cfg.DeviceControl.Actions.SetVolume = false
	}
	if disabled["set_ringer_mode"] {
		cfg.DeviceControl.Actions.SetRingerMode = false
	}
	if disabled["set_dnd"] {
		cfg.DeviceControl.Actions.SetDND = false
	}
	if disabled["set_brightness"] {
		cfg.DeviceControl.Actions.SetBrightness = false
	}
	// Settings
	if disabled["open_settings"] {
		cfg.Settings.Actions.OpenSettings = false
	}
	// Web
	if disabled["open_url"] {
		cfg.Web.Actions.OpenURL = false
	}
	if disabled["web_search"] {
		cfg.Web.Actions.WebSearch = false
	}
	// Clipboard
	if disabled["clipboard_copy"] {
		cfg.Clipboard.Actions.ClipboardCopy = false
	}
	if disabled["clipboard_read"] {
		cfg.Clipboard.Actions.ClipboardRead = false
	}
	// Notifications
	if disabled["read_notifications"] {
		cfg.Notifications.Actions.ReadNotifications = false
	}
}

func migrateV11ToV12(cfg *Config) {
	// Saved model profiles: swapping to the next one when a model fails is on by default.
	cfg.Models.AutoSwap = true
}

func migrateV12ToV13(cfg *Config) {
	// New remote actions follow the switch of their closest existing action.
	cfg.Tools.Android.Communication.Actions.SendWhatsApp = cfg.Tools.Android.Communication.Actions.ComposeSMS
	cfg.Tools.Android.Clipboard.Actions.AddNote = cfg.Tools.Android.Clipboard.Actions.ClipboardCopy
}

func migrateV13ToV14(cfg *Config) {
	// Reminders follow the switch of alarms.
	a := &cfg.Tools.Android.Alarm.Actions
	a.SetReminder = a.SetAlarm
	a.ListReminders = a.SetAlarm
	a.DeleteReminder = a.SetAlarm
}

// Models saved before the vision flag existed keep reading pictures if they are known to, and
// Gemini, OpenRouter and Z.ai keys get their vision models.
func migrateV14ToV15(cfg *Config) {
	for i := range cfg.Models.Profiles {
		p := &cfg.Models.Profiles[i]
		p.Vision = p.Vision || KnownVision(p.Model)
	}
	list := cfg.Models.Profiles
	if len(list) == 0 {
		if cfg.LLM.APIKey == "" {
			return
		}
		list = []ModelProfile{cfg.LLMProfile()}
	}
	if more := AddVisionDefaults(list); len(more) > len(list) {
		if len(cfg.Models.Profiles) == 0 {
			cfg.Models.Active, cfg.Models.AutoSwap = list[0].Name, true
		}
		cfg.Models.Profiles = more
	}
}

// The separate vision list is gone: its models move to the top of the one list, marked Vision,
// so pictures keep going to the same model first.
func migrateV15ToV16(cfg *Config) {
	old := cfg.Vision
	cfg.Vision = ModelsConfig{}
	if len(old.Profiles) == 0 {
		return
	}
	rest := slices.Clone(cfg.Models.Profiles)
	if len(rest) == 0 && cfg.LLM.Model != "" && (cfg.LLM.APIKey != "" || cfg.LLM.BaseURL != "") {
		rest = []ModelProfile{cfg.LLMProfile()}
		cfg.Models.Active, cfg.Models.AutoSwap = rest[0].Name, true
	}
	// The active vision model was tried first, so it goes first.
	slices.SortStableFunc(old.Profiles, func(a, b ModelProfile) int {
		return strings.Compare(boolKey(a.Name != old.Active), boolKey(b.Name != old.Active))
	})
	var front []ModelProfile
	for _, v := range old.Profiles {
		if v.VisionModel != "" {
			v.Model, v.VisionModel = v.VisionModel, ""
		}
		same := func(p ModelProfile) bool {
			return p.APIKey == v.APIKey && p.BaseURL == v.BaseURL && ModelID(p.Model, p.BaseURL) == ModelID(v.Model, v.BaseURL)
		}
		if slices.ContainsFunc(front, same) {
			continue
		}
		if i := slices.IndexFunc(rest, same); i >= 0 {
			v = rest[i]
			v.Disabled = false
			rest = slices.Delete(rest, i, i+1)
		} else {
			v.Name = UniqueName(v.Name, append(slices.Clone(front), rest...))
		}
		v.Vision = true
		front = append(front, v)
	}
	cfg.Models.Profiles = append(front, rest...)
	if cfg.Models.Active == "" {
		cfg.Models.Active = cfg.Models.Profiles[0].Name
	}
}

func boolKey(b bool) string {
	if b {
		return "1"
	}
	return "0"
}
