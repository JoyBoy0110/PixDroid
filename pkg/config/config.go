package config

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"

	"github.com/caarlos0/env/v11"
)

// FlexibleStringSlice is a []string that also accepts JSON numbers,
// so allow_from can contain both "123" and 123.
type FlexibleStringSlice []string

func (f *FlexibleStringSlice) UnmarshalJSON(data []byte) error {
	// Try []string first
	var ss []string
	if err := json.Unmarshal(data, &ss); err == nil {
		*f = ss
		return nil
	}

	// Try []interface{} to handle mixed types
	var raw []interface{}
	if err := json.Unmarshal(data, &raw); err != nil {
		return err
	}

	result := make([]string, 0, len(raw))
	for _, v := range raw {
		switch val := v.(type) {
		case string:
			result = append(result, val)
		case float64:
			result = append(result, fmt.Sprintf("%.0f", val))
		default:
			result = append(result, fmt.Sprintf("%v", val))
		}
	}
	*f = result
	return nil
}

type LLMConfig struct {
	Model  string `json:"model" label:"Model" env:"PIXDROID_LLM_MODEL"`
	APIKey string `json:"api_key" label:"API Key" env:"PIXDROID_LLM_API_KEY"`
	// VisionModel is used instead of Model for turns that contain an image (optional).
	VisionModel string `json:"vision_model" label:"Vision Model" env:"PIXDROID_LLM_VISION_MODEL"`
	// RetrySlowAfter abandons and repeats a model call that has produced nothing for this many seconds (0 = off).
	RetrySlowAfter int    `json:"retry_slow_after" label:"Retry slow replies after (seconds, 0 = off)" env:"PIXDROID_LLM_RETRY_SLOW_AFTER"`
	BaseURL        string `json:"base_url" label:"Base URL" env:"PIXDROID_LLM_BASE_URL"`
}

// ModelProfile is one saved model setup (provider/model, key, endpoint) the user can swap to.
type ModelProfile struct {
	Name        string `json:"name"`
	Model       string `json:"model"`
	APIKey      string `json:"api_key"`
	BaseURL     string `json:"base_url"`
	VisionModel string `json:"vision_model"`
	// Vision marks a model that reads pictures; only those are used for picture turns.
	Vision   bool `json:"vision"`
	Disabled bool `json:"disabled,omitempty"`
	// Details of the service, kept so an exported model list imports back unchanged.
	Provider     string `json:"provider,omitempty"`
	ProviderName string `json:"provider_name,omitempty"`
	AccountID    string `json:"account_id,omitempty"`
	KeyURL       string `json:"key_url,omitempty"`
	Note         string `json:"note,omitempty"`
}

// EmailConfig is the mail account the send_email tool uses (SMTP). Set from Preferences → Email.
type EmailConfig struct {
	Host     string `json:"host"`
	Port     int    `json:"port"`
	Username string `json:"username"`
	Password string `json:"password"`
	// From is the sender address; blank means Username.
	From string `json:"from"`
	// Google means the account is signed in with Google on the phone, so there is no password.
	Google bool `json:"google,omitempty"`
}

// GoogleConfig holds the Google services switched on beyond mail (Preferences → You and accounts).
type GoogleConfig struct {
	DriveRead  bool `json:"drive_read"`
	DriveWrite bool `json:"drive_write"`
}

// Configured reports whether a mail account is set up.
func (e EmailConfig) Configured() bool {
	return e.Host != "" && e.Username != "" && (e.Password != "" || e.Google)
}

// ModelsConfig holds the saved model profiles. When Profiles is empty the plain llm.* fields are used.
type ModelsConfig struct {
	Profiles []ModelProfile `json:"profiles"`
	// Active is the profile used first.
	Active string `json:"active"`
	// AutoSwap moves on to the next profile when the active one fails (rate limit, outage, bad key).
	AutoSwap bool `json:"auto_swap"`
}

type Config struct {
	Version int       `json:"version"`
	LLM     LLMConfig `json:"llm" label:"LLM"`
	// Models are saved model profiles with quick/auto swap (Preferences → Models).
	Models ModelsConfig `json:"models"`
	// Vision is a separate set of saved models used only for turns with a picture (Preferences → Assistant → Vision model).
	// It is independent of Models: its own list, active model and auto-swap.
	Vision ModelsConfig `json:"vision"`
	// Email is the SMTP account behind the send_email tool (Preferences → Email).
	Email       EmailConfig       `json:"email"`
	Google      GoogleConfig      `json:"google"`
	Agents      AgentsConfig      `json:"agents" label:"Agent Defaults"`
	Channels    ChannelsConfig    `json:"channels" label:"Messaging Channels"`
	Gateway     GatewayConfig     `json:"gateway" label:"Gateway"`
	Tools       ToolsConfig       `json:"tools" label:"Tool Settings"`
	Heartbeat   HeartbeatConfig   `json:"heartbeat" label:"Heartbeat"`
	DailyReview DailyReviewConfig `json:"daily_review" label:"Daily Brief"`
	// FastActions answers simple successful device actions from the tool result, skipping a model call.
	FastActions bool `json:"fast_actions" label:"Fast Actions" env:"PIXDROID_FAST_ACTIONS"`
	// UserName is what the assistant should call the user. Set from the app's Account settings.
	UserName string `json:"user_name" label:"Call me" env:"PIXDROID_USER_NAME"`
	// DebugLog keeps an on-device trail of what the agent did (see Preferences → Debug).
	DebugLog   bool             `json:"debug_log" label:"Debug Log" env:"PIXDROID_DEBUG_LOG"`
	RateLimits RateLimitsConfig `json:"rate_limits" label:"Rate Limits"`
	mu         sync.RWMutex
}

type AgentsConfig struct {
	Defaults AgentDefaults `json:"defaults" label:"Defaults"`
}

type AgentDefaults struct {
	Workspace           string  `json:"workspace" label:"Workspace" env:"PIXDROID_AGENTS_DEFAULTS_WORKSPACE"`
	DataDir             string  `json:"data_dir" label:"Data Directory" env:"PIXDROID_AGENTS_DEFAULTS_DATA_DIR"`
	RestrictToWorkspace bool    `json:"restrict_to_workspace" label:"Restrict to Workspace" env:"PIXDROID_AGENTS_DEFAULTS_RESTRICT_TO_WORKSPACE"`
	MaxTokens           int     `json:"max_tokens" label:"Max Tokens" env:"PIXDROID_AGENTS_DEFAULTS_MAX_TOKENS"`
	ContextWindow       int     `json:"context_window" label:"Context Window" env:"PIXDROID_AGENTS_DEFAULTS_CONTEXT_WINDOW"`
	Temperature         float64 `json:"temperature" label:"Temperature" env:"PIXDROID_AGENTS_DEFAULTS_TEMPERATURE"`
	MaxToolIterations   int     `json:"max_tool_iterations" label:"Max Tool Iterations" env:"PIXDROID_AGENTS_DEFAULTS_MAX_TOOL_ITERATIONS"`
	QueueMessages       bool    `json:"queue_messages" label:"Queue Messages" env:"PIXDROID_AGENTS_DEFAULTS_QUEUE_MESSAGES"`
	ShowErrors          bool    `json:"show_errors" label:"Show Errors" env:"PIXDROID_AGENTS_DEFAULTS_SHOW_ERRORS"`
	ShowWarnings        bool    `json:"show_warnings" label:"Show Warnings" env:"PIXDROID_AGENTS_DEFAULTS_SHOW_WARNINGS"`
}

type ChannelsConfig struct {
	WhatsApp  WhatsAppConfig  `json:"whatsapp" label:"WhatsApp"`
	Telegram  TelegramConfig  `json:"telegram" label:"Telegram"`
	Discord   DiscordConfig   `json:"discord" label:"Discord"`
	Slack     SlackConfig     `json:"slack" label:"Slack"`
	LINE      LINEConfig      `json:"line" label:"LINE"`
	WebSocket WebSocketConfig `json:"websocket" label:"WebSocket"`
}

type WhatsAppConfig struct {
	Enabled   bool                `json:"enabled" label:"Enabled" env:"PIXDROID_CHANNELS_WHATSAPP_ENABLED"`
	BridgeURL string              `json:"bridge_url" label:"Bridge URL" env:"PIXDROID_CHANNELS_WHATSAPP_BRIDGE_URL"`
	AllowFrom FlexibleStringSlice `json:"allow_from" label:"Allow From" env:"PIXDROID_CHANNELS_WHATSAPP_ALLOW_FROM"`
}

type TelegramConfig struct {
	Enabled   bool                `json:"enabled" label:"Enabled" env:"PIXDROID_CHANNELS_TELEGRAM_ENABLED"`
	Token     string              `json:"token" label:"Token" env:"PIXDROID_CHANNELS_TELEGRAM_TOKEN"`
	Proxy     string              `json:"proxy" label:"Proxy" env:"PIXDROID_CHANNELS_TELEGRAM_PROXY"`
	AllowFrom FlexibleStringSlice `json:"allow_from" label:"Allow From" env:"PIXDROID_CHANNELS_TELEGRAM_ALLOW_FROM"`
}

type DiscordConfig struct {
	Enabled   bool                `json:"enabled" label:"Enabled" env:"PIXDROID_CHANNELS_DISCORD_ENABLED"`
	Token     string              `json:"token" label:"Token" env:"PIXDROID_CHANNELS_DISCORD_TOKEN"`
	AllowFrom FlexibleStringSlice `json:"allow_from" label:"Allow From" env:"PIXDROID_CHANNELS_DISCORD_ALLOW_FROM"`
}

type SlackConfig struct {
	Enabled   bool                `json:"enabled" label:"Enabled" env:"PIXDROID_CHANNELS_SLACK_ENABLED"`
	BotToken  string              `json:"bot_token" label:"Bot Token" env:"PIXDROID_CHANNELS_SLACK_BOT_TOKEN"`
	AppToken  string              `json:"app_token" label:"App Token" env:"PIXDROID_CHANNELS_SLACK_APP_TOKEN"`
	AllowFrom FlexibleStringSlice `json:"allow_from" label:"Allow From" env:"PIXDROID_CHANNELS_SLACK_ALLOW_FROM"`
}

type LINEConfig struct {
	Enabled            bool                `json:"enabled" label:"Enabled" env:"PIXDROID_CHANNELS_LINE_ENABLED"`
	ChannelSecret      string              `json:"channel_secret" label:"Channel Secret" env:"PIXDROID_CHANNELS_LINE_CHANNEL_SECRET"`
	ChannelAccessToken string              `json:"channel_access_token" label:"Channel Access Token" env:"PIXDROID_CHANNELS_LINE_CHANNEL_ACCESS_TOKEN"`
	WebhookHost        string              `json:"webhook_host" label:"Webhook Host" env:"PIXDROID_CHANNELS_LINE_WEBHOOK_HOST"`
	WebhookPort        int                 `json:"webhook_port" label:"Webhook Port" env:"PIXDROID_CHANNELS_LINE_WEBHOOK_PORT"`
	WebhookPath        string              `json:"webhook_path" label:"Webhook Path" env:"PIXDROID_CHANNELS_LINE_WEBHOOK_PATH"`
	AllowFrom          FlexibleStringSlice `json:"allow_from" label:"Allow From" env:"PIXDROID_CHANNELS_LINE_ALLOW_FROM"`
}

type WebSocketConfig struct {
	Enabled   bool                `json:"enabled" label:"Enabled" env:"PIXDROID_CHANNELS_WEBSOCKET_ENABLED"`
	Host      string              `json:"host" label:"Host" env:"PIXDROID_CHANNELS_WEBSOCKET_HOST"`
	Port      int                 `json:"port" label:"Port" env:"PIXDROID_CHANNELS_WEBSOCKET_PORT"`
	Path      string              `json:"path" label:"Path" env:"PIXDROID_CHANNELS_WEBSOCKET_PATH"`
	APIKey    string              `json:"api_key" label:"API Key" env:"PIXDROID_CHANNELS_WEBSOCKET_API_KEY"`
	AllowFrom FlexibleStringSlice `json:"allow_from" label:"Allow From" env:"PIXDROID_CHANNELS_WEBSOCKET_ALLOW_FROM"`
}

type HeartbeatConfig struct {
	Enabled  bool `json:"enabled" label:"Enabled" env:"PIXDROID_HEARTBEAT_ENABLED"`
	Interval int  `json:"interval" label:"Interval" env:"PIXDROID_HEARTBEAT_INTERVAL"` // minutes, min 5
}

// DailyReviewConfig schedules a once-a-day briefing (calendar, notifications, reminders).
type DailyReviewConfig struct {
	Enabled bool   `json:"enabled" label:"Enabled" env:"PIXDROID_DAILY_REVIEW_ENABLED"`
	Time    string `json:"time" label:"Time (HH:MM)" env:"PIXDROID_DAILY_REVIEW_TIME"`
	Prompt  string `json:"prompt" label:"Prompt" env:"PIXDROID_DAILY_REVIEW_PROMPT"` // empty = built-in prompt
	// Sections to include: calendar, notifications, memory, weather, now_playing.
	Sections string `json:"sections" label:"Sections" env:"PIXDROID_DAILY_REVIEW_SECTIONS"`
	// Length is short, normal or detailed.
	Length string `json:"length" label:"Length" env:"PIXDROID_DAILY_REVIEW_LENGTH"`
	// City is used for the weather when the phone location is unavailable.
	City string `json:"city" label:"City (weather fallback)" env:"PIXDROID_DAILY_REVIEW_CITY"`
}

type RateLimitsConfig struct {
	MaxToolCallsPerMinute int `json:"max_tool_calls_per_minute" label:"Max Tool Calls Per Minute" env:"PIXDROID_RATE_LIMITS_MAX_TOOL_CALLS_PER_MINUTE"` // 0 = unlimited
	MaxRequestsPerMinute  int `json:"max_requests_per_minute" label:"Max Requests Per Minute" env:"PIXDROID_RATE_LIMITS_MAX_REQUESTS_PER_MINUTE"`       // 0 = unlimited
}

type GatewayConfig struct {
	Port   int    `json:"port" label:"Port" env:"PIXDROID_GATEWAY_PORT"`
	APIKey string `json:"api_key" label:"API Key" env:"PIXDROID_GATEWAY_API_KEY"`
}

type BraveConfig struct {
	Enabled    bool   `json:"enabled" label:"Enabled" env:"PIXDROID_TOOLS_WEB_BRAVE_ENABLED"`
	APIKey     string `json:"api_key" label:"API Key" env:"PIXDROID_TOOLS_WEB_BRAVE_API_KEY"`
	MaxResults int    `json:"max_results" label:"Max Results" env:"PIXDROID_TOOLS_WEB_BRAVE_MAX_RESULTS"`
}

type DuckDuckGoConfig struct {
	Enabled    bool `json:"enabled" label:"Enabled" env:"PIXDROID_TOOLS_WEB_DUCKDUCKGO_ENABLED"`
	MaxResults int  `json:"max_results" label:"Max Results" env:"PIXDROID_TOOLS_WEB_DUCKDUCKGO_MAX_RESULTS"`
}

type WebToolsConfig struct {
	Brave      BraveConfig      `json:"brave" label:"Brave Search"`
	DuckDuckGo DuckDuckGoConfig `json:"duckduckgo" label:"DuckDuckGo"`
}

type ExecToolsConfig struct {
	Enabled bool `json:"enabled" label:"Enabled" env:"PIXDROID_TOOLS_EXEC_ENABLED"`
}

type MCPServerConfig struct {
	// Stdio transport
	Command string            `json:"command,omitempty"`
	Args    []string          `json:"args,omitempty"`
	Env     map[string]string `json:"env,omitempty"`
	// HTTP transport
	URL     string            `json:"url,omitempty"`
	Headers map[string]string `json:"headers,omitempty"`
	// Common
	Description string `json:"description"`
	Enabled     bool   `json:"enabled"`
	IdleTimeout int    `json:"idle_timeout,omitempty"` // seconds, default 300
}

// ── Per-category action structs ──

type AppActions struct {
	SearchApps bool `json:"search_apps" label:"Search Apps"`
	AppInfo    bool `json:"app_info"    label:"App Info"`
	LaunchApp  bool `json:"launch_app"  label:"Launch App"`
}

type UIActions struct {
	Screenshot bool `json:"screenshot"   label:"Screenshot"`
	GetUITree  bool `json:"get_ui_tree"  label:"Get UI Tree"`
	Tap        bool `json:"tap"          label:"Tap"`
	Swipe      bool `json:"swipe"        label:"Swipe"`
	Text       bool `json:"text"         label:"Text Input"`
	KeyEvent   bool `json:"keyevent"     label:"Key Event"`
	ReadScreen bool `json:"read_screen"  label:"Read Screen"`
}

type IntentActions struct {
	Broadcast bool `json:"broadcast" label:"Broadcast"`
	Intent    bool `json:"intent"    label:"Send Intent"`
}

type AlarmActions struct {
	SetAlarm     bool `json:"set_alarm"      label:"Set Alarm"`
	SetTimer     bool `json:"set_timer"      label:"Set Timer"`
	DismissAlarm bool `json:"dismiss_alarm"  label:"Dismiss Alarm"`
	ShowAlarms   bool `json:"show_alarms"    label:"Show Alarms"`

	SetReminder    bool `json:"set_reminder"     label:"Set Reminder"`
	ListReminders  bool `json:"list_reminders"   label:"List Reminders"`
	DeleteReminder bool `json:"delete_reminder"  label:"Delete Reminder"`
}

type CalendarActions struct {
	CreateEvent   bool `json:"create_event"   label:"Create Event"`
	QueryEvents   bool `json:"query_events"   label:"Query Events"`
	UpdateEvent   bool `json:"update_event"   label:"Update Event"`
	DeleteEvent   bool `json:"delete_event"   label:"Delete Event"`
	ListCalendars bool `json:"list_calendars" label:"List Calendars"`
	MoveEvents    bool `json:"move_events"    label:"Move Events"`
	AddReminder   bool `json:"add_reminder"   label:"Add Reminder"`
}

type ContactsActions struct {
	SearchContacts   bool `json:"search_contacts"    label:"Search Contacts"`
	GetContactDetail bool `json:"get_contact_detail" label:"Get Contact Detail"`
	AddContact       bool `json:"add_contact"        label:"Add Contact"`
}

type CommunicationActions struct {
	Dial         bool `json:"dial"          label:"Dial"`
	Call         bool `json:"call"          label:"Call"`
	ComposeSMS   bool `json:"compose_sms"   label:"Compose SMS"`
	ComposeEmail bool `json:"compose_email" label:"Compose Email"`
	SendWhatsApp bool `json:"send_whatsapp" label:"Send WhatsApp"`
}

type MediaActions struct {
	PlayPause       bool `json:"media_play_pause"  label:"Play/Pause"`
	Next            bool `json:"media_next"        label:"Next"`
	Previous        bool `json:"media_previous"    label:"Previous"`
	PlayMusicSearch bool `json:"play_music_search" label:"Play Music Search"`
	NowPlaying      bool `json:"now_playing"       label:"Now Playing"`
}

type NavigationActions struct {
	Navigate           bool `json:"navigate"             label:"Navigate"`
	SearchNearby       bool `json:"search_nearby"        label:"Search Nearby"`
	ShowMap            bool `json:"show_map"             label:"Show Map"`
	GetCurrentLocation bool `json:"get_current_location" label:"Get Current Location"`
}

type DeviceControlActions struct {
	Flashlight    bool `json:"flashlight"      label:"Flashlight"`
	SetVolume     bool `json:"set_volume"      label:"Set Volume"`
	SetRingerMode bool `json:"set_ringer_mode" label:"Set Ringer Mode"`
	SetDND        bool `json:"set_dnd"         label:"Set DND"`
	SetBrightness bool `json:"set_brightness"  label:"Set Brightness"`
}

type SettingsActions struct {
	OpenSettings bool `json:"open_settings" label:"Open Settings"`
}

type WebActions struct {
	OpenURL   bool `json:"open_url"    label:"Open URL"`
	WebSearch bool `json:"web_search"  label:"Web Search"`
}

type ClipboardActions struct {
	ClipboardCopy bool `json:"clipboard_copy" label:"Copy"`
	ClipboardRead bool `json:"clipboard_read" label:"Read"`
	AddNote       bool `json:"add_note"       label:"Add Note"`
}

type NotificationsActions struct {
	ReadNotifications bool `json:"read_notifications" label:"Read Notifications"`
}

// ── Category wrappers (Enabled toggle + Actions) ──

type AppCategory struct {
	Enabled bool       `json:"enabled" label:"App"`
	Actions AppActions `json:"actions" label:""`
}

type UICategory struct {
	Enabled bool      `json:"enabled" label:"UI Automation"`
	Actions UIActions `json:"actions" label:""`
}

type IntentCategory struct {
	Enabled bool          `json:"enabled" label:"Intent"`
	Actions IntentActions `json:"actions" label:""`
}

type AlarmCategory struct {
	Enabled bool         `json:"enabled" label:"Alarm"`
	Actions AlarmActions `json:"actions" label:""`
}

type CalendarCategory struct {
	Enabled    bool            `json:"enabled"     label:"Calendar"`
	CalendarID string          `json:"calendar_id" label:"Calendar Account"`
	Actions    CalendarActions `json:"actions"      label:""`
}

type ContactsCategory struct {
	Enabled bool            `json:"enabled" label:"Contacts"`
	Actions ContactsActions `json:"actions" label:""`
}

type CommunicationCategory struct {
	Enabled bool                 `json:"enabled" label:"Communication"`
	Actions CommunicationActions `json:"actions" label:""`
}

type MediaCategory struct {
	Enabled bool         `json:"enabled" label:"Media"`
	Actions MediaActions `json:"actions" label:""`
}

type NavigationCategory struct {
	Enabled bool              `json:"enabled" label:"Navigation"`
	Actions NavigationActions `json:"actions" label:""`
}

type DeviceControlCategory struct {
	Enabled bool                 `json:"enabled" label:"Device Control"`
	Actions DeviceControlActions `json:"actions" label:""`
}

type SettingsCategory struct {
	Enabled bool            `json:"enabled" label:"Settings"`
	Actions SettingsActions `json:"actions" label:""`
}

type WebCategory struct {
	Enabled bool       `json:"enabled" label:"Web"`
	Actions WebActions `json:"actions" label:""`
}

type ClipboardCategory struct {
	Enabled bool             `json:"enabled" label:"Clipboard"`
	Actions ClipboardActions `json:"actions" label:""`
}

type NotificationsCategory struct {
	Enabled bool                 `json:"enabled" label:"Notifications"`
	Actions NotificationsActions `json:"actions" label:""`
}

type AndroidToolsConfig struct {
	Enabled         bool                  `json:"enabled"                    label:"Enabled" env:"PIXDROID_TOOLS_ANDROID_ENABLED"`
	App             AppCategory           `json:"app"                       label:"App"`
	UI              UICategory            `json:"ui"                        label:"UI Automation"`
	Intent          IntentCategory        `json:"intent"                    label:"Intent"`
	Alarm           AlarmCategory         `json:"alarm"                     label:"Alarm"`
	Calendar        CalendarCategory      `json:"calendar"                  label:"Calendar"`
	Contacts        ContactsCategory      `json:"contacts"                  label:"Contacts"`
	Communication   CommunicationCategory `json:"communication"            label:"Communication"`
	Media           MediaCategory         `json:"media"                     label:"Media"`
	Navigation      NavigationCategory    `json:"navigation"               label:"Navigation"`
	DeviceControl   DeviceControlCategory `json:"device_control"           label:"Device Control"`
	Settings        SettingsCategory      `json:"settings"                 label:"Settings"`
	Web             WebCategory           `json:"web"                      label:"Web"`
	Clipboard       ClipboardCategory     `json:"clipboard"                label:"Clipboard"`
	Notifications   NotificationsCategory `json:"notifications"            label:"Notifications"`
	DisabledActions []string              `json:"disabled_actions,omitempty" label:""`
}

type MemoryToolsConfig struct {
	Enabled bool `json:"enabled" label:"Enabled" env:"PIXDROID_TOOLS_MEMORY_ENABLED"`
}

type ToolsConfig struct {
	Web     WebToolsConfig             `json:"web" label:"Web Search"`
	Exec    ExecToolsConfig            `json:"exec" label:"Shell Exec"`
	Android AndroidToolsConfig         `json:"android" label:"Android"`
	Memory  MemoryToolsConfig          `json:"memory" label:"Memory"`
	MCP     map[string]MCPServerConfig `json:"mcp,omitempty" label:"MCP Servers"`
}

func DefaultConfig() *Config {
	return &Config{
		Version: ConfigVersion,
		Models:  ModelsConfig{AutoSwap: true},
		LLM: LLMConfig{
			RetrySlowAfter: 10,
			Model:          "",
		},
		Agents: AgentsConfig{
			Defaults: AgentDefaults{
				Workspace:           "~/.pixdroid/workspace",
				DataDir:             "~/.pixdroid/data",
				RestrictToWorkspace: true,
				MaxTokens:           8192,
				ContextWindow:       128000,
				Temperature:         0,
				MaxToolIterations:   10,
				ShowErrors:          true,
				ShowWarnings:        true,
			},
		},
		Channels: ChannelsConfig{
			WhatsApp: WhatsAppConfig{
				Enabled:   false,
				BridgeURL: "ws://localhost:3001",
				AllowFrom: FlexibleStringSlice{},
			},
			Telegram: TelegramConfig{
				Enabled:   false,
				Token:     "",
				AllowFrom: FlexibleStringSlice{},
			},
			Discord: DiscordConfig{
				Enabled:   false,
				Token:     "",
				AllowFrom: FlexibleStringSlice{},
			},
			Slack: SlackConfig{
				Enabled:   false,
				BotToken:  "",
				AppToken:  "",
				AllowFrom: FlexibleStringSlice{},
			},
			LINE: LINEConfig{
				Enabled:            false,
				ChannelSecret:      "",
				ChannelAccessToken: "",
				WebhookHost:        "127.0.0.1",
				WebhookPort:        18791,
				WebhookPath:        "/webhook/line",
				AllowFrom:          FlexibleStringSlice{},
			},
			WebSocket: WebSocketConfig{
				Enabled:   true,
				Host:      "127.0.0.1",
				Port:      18793,
				Path:      "/ws",
				AllowFrom: FlexibleStringSlice{},
			},
		},
		Gateway: GatewayConfig{
			Port: 18790,
		},
		Tools: ToolsConfig{
			Exec: ExecToolsConfig{
				Enabled: false,
			},
			Android: DefaultAndroidToolsConfig(),
			Memory: MemoryToolsConfig{
				Enabled: true,
			},
			Web: WebToolsConfig{
				Brave: BraveConfig{
					Enabled:    false,
					APIKey:     "",
					MaxResults: 5,
				},
				DuckDuckGo: DuckDuckGoConfig{
					Enabled:    true,
					MaxResults: 5,
				},
			},
		},
		Heartbeat: HeartbeatConfig{
			Enabled:  true,
			Interval: 30, // default 30 minutes
		},
		DebugLog:    true,
		FastActions: true,
		DailyReview: DailyReviewConfig{
			Enabled:  false,
			Time:     "08:00",
			Sections: "calendar,notifications,memory,weather",
			Length:   "normal",
		},
		RateLimits: RateLimitsConfig{
			MaxToolCallsPerMinute: 30,
			MaxRequestsPerMinute:  15,
		},
	}
}

// legacyEnvAliases copies CLAWDROID_* variables (the pre-rename prefix) to their
// PIXDROID_* equivalents when the new name is not already set.
func legacyEnvAliases() {
	for _, kv := range os.Environ() {
		name, val, ok := strings.Cut(kv, "=")
		if !ok || !strings.HasPrefix(name, "CLAWDROID_") {
			continue
		}
		newName := "PIXDROID_" + strings.TrimPrefix(name, "CLAWDROID_")
		if _, set := os.LookupEnv(newName); !set {
			_ = os.Setenv(newName, val)
		}
	}
}

// MigrateLegacyHome renames ~/.clawdroid to ~/.pixdroid when only the old one exists.
func MigrateLegacyHome(home string) {
	oldDir := filepath.Join(home, ".clawdroid")
	newDir := filepath.Join(home, ".pixdroid")
	if _, err := os.Stat(newDir); err == nil {
		return
	}
	if st, err := os.Stat(oldDir); err == nil && st.IsDir() {
		_ = os.Rename(oldDir, newDir)
	}
}

func LoadConfig(path string) (*Config, error) {
	legacyEnvAliases()
	cfg := DefaultConfig()

	data, err := os.ReadFile(path)
	if err != nil {
		if os.IsNotExist(err) {
			return cfg, nil
		}
		return nil, err
	}

	cfg.Version = 0 // Reset so missing "version" in JSON is treated as 0
	if err := json.Unmarshal(data, cfg); err != nil {
		return nil, err
	}

	if err := env.Parse(cfg); err != nil {
		return nil, err
	}

	if migrateConfig(cfg) {
		_ = saveConfigLocked(path, cfg)
	}

	return cfg, nil
}

func SaveConfig(path string, cfg *Config) error {
	cfg.mu.RLock()
	defer cfg.mu.RUnlock()
	return saveConfigLocked(path, cfg)
}

// SaveConfigLocked writes cfg to path without acquiring cfg's mutex.
// Use this when the caller manages synchronization externally.
func SaveConfigLocked(path string, cfg *Config) error {
	return saveConfigLocked(path, cfg)
}

func saveConfigLocked(path string, cfg *Config) error {
	data, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return err
	}

	dir := filepath.Dir(path)
	if err := os.MkdirAll(dir, 0755); err != nil {
		return err
	}

	return os.WriteFile(path, data, 0600)
}

func (c *Config) Lock()    { c.mu.Lock() }
func (c *Config) Unlock()  { c.mu.Unlock() }
func (c *Config) RLock()   { c.mu.RLock() }
func (c *Config) RUnlock() { c.mu.RUnlock() }

// CopyFrom copies all configuration fields from src into c.
// The caller must hold c's write lock. src's mutex is not acquired.
func (c *Config) CopyFrom(src *Config) {
	c.Version = src.Version
	c.LLM = src.LLM
	c.Models = src.Models
	c.Vision = src.Vision
	c.Email = src.Email
	c.Google = src.Google
	c.Agents = src.Agents
	c.Channels = src.Channels
	c.Gateway = src.Gateway
	c.Tools = src.Tools
	c.Heartbeat = src.Heartbeat
	c.DailyReview = src.DailyReview
	c.DebugLog = src.DebugLog
	c.FastActions = src.FastActions
	c.UserName = src.UserName
	c.RateLimits = src.RateLimits
}

func (c *Config) WorkspacePath() string {
	c.mu.RLock()
	defer c.mu.RUnlock()
	return expandHome(c.Agents.Defaults.Workspace)
}

func (c *Config) DataPath() string {
	c.mu.RLock()
	defer c.mu.RUnlock()
	return expandHome(c.Agents.Defaults.DataDir)
}

// DefaultAndroidToolsConfig returns the default AndroidToolsConfig with
// all categories and actions enabled (except Contacts/Communication for privacy).
func DefaultAndroidToolsConfig() AndroidToolsConfig {
	allApp := AppActions{SearchApps: true, AppInfo: true, LaunchApp: true}
	allUI := UIActions{Screenshot: true, GetUITree: true, Tap: true, Swipe: true, Text: true, KeyEvent: true, ReadScreen: true}
	allIntent := IntentActions{Broadcast: true, Intent: true}
	allAlarm := AlarmActions{SetAlarm: true, SetTimer: true, DismissAlarm: true, ShowAlarms: true, SetReminder: true, ListReminders: true, DeleteReminder: true}
	allCalendar := CalendarActions{CreateEvent: true, QueryEvents: true, UpdateEvent: true, DeleteEvent: true, ListCalendars: true, AddReminder: true, MoveEvents: true}
	allContacts := ContactsActions{SearchContacts: true, GetContactDetail: true, AddContact: true}
	allComm := CommunicationActions{Dial: true, Call: true, ComposeSMS: true, ComposeEmail: true, SendWhatsApp: true}
	allMedia := MediaActions{PlayPause: true, Next: true, Previous: true, PlayMusicSearch: true, NowPlaying: true}
	allNav := NavigationActions{Navigate: true, SearchNearby: true, ShowMap: true, GetCurrentLocation: true}
	allDevice := DeviceControlActions{Flashlight: true, SetVolume: true, SetRingerMode: true, SetDND: true, SetBrightness: true}
	allSettings := SettingsActions{OpenSettings: true}
	allWeb := WebActions{OpenURL: true, WebSearch: true}
	allClipboard := ClipboardActions{ClipboardCopy: true, ClipboardRead: true, AddNote: true}
	allNotifications := NotificationsActions{ReadNotifications: true}

	return AndroidToolsConfig{
		Enabled:       true,
		App:           AppCategory{Enabled: true, Actions: allApp},
		UI:            UICategory{Enabled: true, Actions: allUI},
		Intent:        IntentCategory{Enabled: true, Actions: allIntent},
		Alarm:         AlarmCategory{Enabled: true, Actions: allAlarm},
		Calendar:      CalendarCategory{Enabled: true, Actions: allCalendar},
		Contacts:      ContactsCategory{Enabled: false, Actions: allContacts},
		Communication: CommunicationCategory{Enabled: false, Actions: allComm},
		Media:         MediaCategory{Enabled: true, Actions: allMedia},
		Navigation:    NavigationCategory{Enabled: true, Actions: allNav},
		DeviceControl: DeviceControlCategory{Enabled: true, Actions: allDevice},
		Settings:      SettingsCategory{Enabled: true, Actions: allSettings},
		Web:           WebCategory{Enabled: true, Actions: allWeb},
		Clipboard:     ClipboardCategory{Enabled: true, Actions: allClipboard},
		Notifications: NotificationsCategory{Enabled: false, Actions: allNotifications},
	}
}

func expandHome(path string) string {
	if path == "" {
		return path
	}
	if path[0] == '~' {
		home, _ := os.UserHomeDir()
		if len(path) > 1 && path[1] == '/' {
			return home + path[1:]
		}
		return home
	}
	return path
}
