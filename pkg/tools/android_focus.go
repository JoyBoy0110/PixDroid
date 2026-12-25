package tools

import (
	"strings"
	"unicode"
)

// categoryKeywords maps android action categories to words (English, Hebrew, Japanese)
// that suggest the user needs them. Matching is a case-insensitive substring test.
var categoryKeywords = map[string][]string{
	"alarm":          {"alarm", "timer", "wake me", "remind", "countdown", "שעון", "טיימר", "התראה", "תעיר", "אזעקה", "アラーム", "タイマー"},
	"calendar":       {"calendar", "calender", "calandar", "meeting", "event", "schedule", "appointment", "agenda", "today", "tomorrow", "tonight", "this week", "next week", "busy", "free time", "ticket", "יומן", "פגישה", "אירוע", "מחר", "היום", "השבוע", "לוח זמנים", "カレンダー", "予定", "会議"},
	"contacts":       {"contact", "phone number", "who is", "number of", "אנשי קשר", "איש קשר", "מספר", "連絡先"},
	"communication":  {"call ", "call\n", "dial", "phone", "sms", "text ", "message", "whatsapp", "email", "mail", "התקשר", "חייג", "תתקשר", "שלח", "הודעה", "אבא", "אמא", "電話", "メッセージ"},
	"media":          {"music", "play", "song", "pause", "skip", "next track", "playlist", "spotify", "youtube", "volume", "playing", "listening", "apple music", "מתנגן", "משמיע", "שיר", "נגן", "מוזיקה", "תנגן", "עצור", "音楽", "再生"},
	"navigation":     {"navigate", "navigation", "directions", "route", "map", "nearby", "near me", "location", "where am i", "drive to", "how to get", "ניווט", "נווט", "מפה", "קרוב", "איך מגיעים", "מיקום", "ナビ", "地図"},
	"device_control": {"brightness", "flashlight", "torch", "wifi", "wi-fi", "bluetooth", "airplane", "do not disturb", "dnd", "rotate", "battery", "בהירות", "פנס", "בלוטות", "מצב טיסה", "אל תפריע", "סוללה", "明るさ"},
	"settings":       {"setting", "settings", "permission", "הגדרות", "הרשאה", "設定"},
	"notifications":  {"notification", "notifications", "alerts", "digest", "summar", "התראות", "הודעות שהגיעו", "通知"},
	"web":            {"search the web", "google", "look up", "website", "http", "url", "browse", "news", "weather", "חפש", "אתר", "חדשות", "מזג אוויר", "検索", "天気"},
	"clipboard":      {"clipboard", "copy", "paste", "העתק", "הדבק", "クリップボード"},
	"app":            {"open ", "launch", "app", "install", "פתח", "אפליקציה", "アプリ"},
	"ui":             {"tap", "click", "swipe", "screenshot", "screen", "scroll", "press", "לחץ", "מסך", "צילום מסך", "スクリーン", "タップ"},
	"intent":         {"intent", "share", "שתף"},
}

// optionalGroups are tools that most requests never need. Each group is offered only when its words
// show up (English, Hebrew, Japanese; be generous) or one of its tools is already in use.
var optionalGroups = []struct{ tools, words []string }{
	{[]string{"read_email", "open_email_attachment", "send_email"}, []string{"mail", "inbox", "attachment", "ticket", "invit", "booking", "reservation", "receipt", "מייל", "דוא", "כרטיס", "הזמנ", "צרופה", "קובץ מצורף", "メール", "受信", "添付", "招待", "予約", "チケット"}},
	{[]string{"google_drive"}, []string{"drive", "file", "document", "doc ", "sheet", "slide", "pdf", "save", "upload", "דרייב", "קובץ", "קבצ", "מסמך", "מסמכ", "גיליון", "שמור", "תשמור", "ドライブ", "ファイル", "書類", "保存"}},
	{[]string{"read_file", "write_file", "append_file", "edit_file", "list_dir", "copy_file"}, []string{"file", "folder", "director", "document", "note", "save", "pdf", "write", "קובץ", "קבצ", "תיקי", "מסמך", "מסמכ", "שמור", "תשמור", "פתק", "ファイル", "フォルダ", "保存", "メモ", "書類"}},
	{[]string{"track_packages"}, []string{"package", "parcel", "deliver", "shipment", "shipping", "shipped", "tracking", "courier", "order", "aliexpress", "shop", "ksp", "חביל", "משלוח", "מעקב", "שליח", "הזמנ", "荷物", "配送", "追跡"}},
	{[]string{"user"}, []string{"user", "profile", "member", "my name", "משתמש", "פרופיל", "ユーザー", "プロフィール"}},
	{[]string{"spawn", "subagent"}, []string{"sub-agent", "subagent", "agent", "spawn", "background", "in parallel", "research", "investigate", "ברקע", "תחקור", "מחקר", "במקביל", "バックグラウンド", "並行", "調査"}},
}

// UnwantedTools lists the optional tools to leave out of a request. It is empty when no android
// category can be inferred from texts and there is no previous turn's category to go on, so an unclear
// request is offered everything.
func UnwantedTools(texts []string, used map[string]bool, previous []string) map[string]bool {
	all := strings.ToLower(strings.Join(texts, "\n"))
	// An unclear request is offered everything, except small talk ("hello", "thanks"), which needs none of
	// the optional tools.
	if len(ClassifyAndroidCategories(all)) == 0 && len(previous) == 0 && !smallTalk(texts) {
		return nil
	}
	has := func(list []string, ok func(string) bool) bool {
		for _, s := range list {
			if ok(s) {
				return true
			}
		}
		return false
	}
	out := map[string]bool{}
	for _, g := range optionalGroups {
		if has(g.words, func(w string) bool { return strings.Contains(all, w) }) || has(g.tools, func(n string) bool { return used[n] }) {
			continue
		}
		for _, n := range g.tools {
			out[n] = true
		}
	}
	return out
}

// smallTalk reports that the latest message is a few words long.
func smallTalk(texts []string) bool {
	return len(texts) > 0 && len(strings.Fields(texts[0])) <= 2 && !strings.ContainsFunc(texts[0], func(r rune) bool { return r >= 0x3000 })
}

// ClassifyAndroidCategories returns the android action categories the text suggests.
// An empty result means "no idea": callers should then expose every category.
func ClassifyAndroidCategories(text string) []string {
	t := strings.ToLower(text) + " "
	var out []string
	for cat, words := range categoryKeywords {
		for _, w := range words {
			if strings.Contains(t, strings.ToLower(w)) {
				out = append(out, cat)
				break
			}
		}
	}
	return withDependencies(out)
}

// categoryDeps lists categories whose actions are useless without another category.
// Calling or messaging someone needs the contacts lookup, for example.
var categoryDeps = map[string][]string{
	"communication": {"contacts"},
}

func withDependencies(cats []string) []string {
	seen := make(map[string]bool, len(cats))
	for _, c := range cats {
		seen[c] = true
	}
	out := append([]string(nil), cats...)
	for _, c := range cats {
		for _, dep := range categoryDeps[c] {
			if !seen[dep] {
				seen[dep] = true
				out = append(out, dep)
			}
		}
	}
	return out
}

// ActionCategory returns the category of an android action ("" if unknown).
func ActionCategory(action string) string {
	for _, a := range allActions {
		if a.Name == action {
			return a.Category
		}
	}
	return ""
}

// SetFocus narrows the actions advertised to the LLM to the given categories.
// A nil or empty slice restores the full set. Execution is never restricted by focus.
func (t *AndroidTool) SetFocus(categories []string) {
	if len(categories) == 0 {
		t.focus = nil
		return
	}
	f := make(map[string]bool, len(categories))
	for _, c := range categories {
		f[c] = true
	}
	t.focus = f
}

// SetBlocked hides the categories the active assistant mode switched off. Unlike focus this is
// also enforced at execution time (see Blocked).
func (t *AndroidTool) SetBlocked(b Blocked) { t.blocked = b }

// HasActions reports whether any action is left to offer.
func (t *AndroidTool) HasActions() bool { return len(t.advertisedActions()) > 0 }

func (t *AndroidTool) advertisedActions() []androidAction {
	var all []androidAction
	for _, a := range enabledActions(t.cfg, t.clientType) {
		if !t.blocked[a.Category] {
			all = append(all, a)
		}
	}
	if len(t.focus) == 0 {
		return all
	}
	out := make([]androidAction, 0, len(all))
	for _, a := range all {
		if t.focus[a.Category] {
			out = append(out, a)
		}
	}
	if len(out) == 0 {
		return all
	}
	return out
}

// IsOrderSensitive reports whether an android action must not run concurrently with
// others (it changes what is on screen or device state that later actions depend on).
func IsOrderSensitive(action string) bool {
	switch ActionCategory(action) {
	case "ui", "device_control", "settings", "app", "intent", "":
		return true
	}
	return false
}

// lastUserText returns the text of the most recent non-empty message from the user.
func LastUserText(contents []string) string {
	for i := len(contents) - 1; i >= 0; i-- {
		if strings.TrimFunc(contents[i], unicode.IsSpace) != "" {
			return contents[i]
		}
	}
	return ""
}
