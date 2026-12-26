package agent

import (
	"strings"
	"unicode"
)

// setting is one thing the user can change in the Android app and where it lives.
// TestSettingsMapMatchesTheApp fails when the app no longer shows one of the labels.
type setting struct {
	section string // screen path under Preferences
	label   string // exact text on screen; empty when the path itself is the answer
	words   string // what people call it, English and Hebrew, "|" separated
}

var settingsMap = []setting{
	{"Wake-up", "Hide the background service notification", "backend notification|background notification|service notification|background service|התראת הרקע|התראת שרת|התראה של הרקע"},
	{"Wake-up", "Hide the listening notification", "listening notification|mic notification|microphone notification|wake notification|wake up notification|wake-up notification|התראת ההאזנה"},
	{"Wake-up", "Run without notifications (test)", "listen without notification|without a notification|without notifications"},
	{"Wake-up", "Listen for my names", "wake word|wake name|wake up name|my names|hey pix|מילת הפעלה|שם ההפעלה"},
	{"Wake-up", "Engine", "wake engine|wake up engine"},
	{"Wake-up > Offline languages", "", "offline language|offline model|שפה לא מקוונת"},
	{"Personality", "", "personality|how you talk|tone|אישיות"},
	{"AI models", "", "model|general model|api key|provider|מודל|מפתח"},
	{"AI models", "Automatic swap", "automatic swap|model swap|swap models"},
	{"AI models > Model list file", "", "export models|import models|model list|model file"},
	{"AI models", "Vision: this model reads pictures", "vision model|picture model|image model|מודל ראייה"},
	{"Voice", "", "voice|speech speed|speed|pitch|tts|text to speech|קול|הקראה"},
	{"Assistant modes", "", "assistant mode|modes|driving mode|workout mode|מצב נהיגה|מצבים"},
	{"Memory", "", "memory|what you remember|זיכרון"},
	{"Pop-up and side key", "When Pix opens", "overlay|chat panel|overlay look|חלון העוזר"},
	{"Pop-up and side key", "Microphone", "tap to talk|keep listening|overlay microphone"},
	{"Pop-up and side key", "Read answers aloud", "read aloud|answers aloud|replies aloud|speak replies|stop talking|הקראת תשובות"},
	{"Ratings", "", "rating|rated answers|דירוג"},
	{"Daily brief", "Send every day", "brief delivery|send the brief|daily review|city for weather|weather city|brief length"},
	{"Daily brief", "Pop-up when I unlock my phone", "brief popup|brief pop up|unlock popup|popup"},
	{"Daily brief", "What the weather card shows", "weather card|weather|air quality|pollen|מזג אוויר"},
	{"Daily brief", "Ignore alerts from apps", "ignore apps|ignored apps|ignore alerts|apps in the brief"},
	{"Daily brief", "", "daily brief|brief|תקציר|סיכום יומי"},
	{"Tools", "", "tool|abilities|ability|turn off calls|clipboard|screen reading|כלים"},
	{"Translate", "", "translate|translation|תרגום"},
	{"Reminders", "", "reminder|תזכורת|תזכורות"},
	{"Reminders > Reminder alert", "", "reminder sound|reminder alert|reminder song|reminder look|צליל תזכורת"},
	{"Routines", "", "routine|שגרה|שגרות"},
	{"Email to calendar", "", "email to calendar|mail to calendar|ticket|tickets|מייל ליומן"},
	{"Calendar, apps and storage > Calendar", "", "calendar|default calendar|calendars|יומן"},
	{"Calendar, apps and storage > Default apps", "", "default app|default apps|alarm app|music app|navigation app|maps app|notes app|אפליקציות ברירת מחדל"},
	{"Calendar, apps and storage > Storage folder", "", "storage folder|folder|תיקייה|אחסון"},
	{"You and accounts", "", "account|google|gmail|drive|sign out|sign in|my name|chats saved|backup|חשבון|גיבוי"},
	{"You and accounts", "Use a mail address that isn't Google", "other email|smtp|mail address|email|מייל"},
	{"Permissions", "", "permission|setup|הרשאות"},
	{"Pop-up and side key", "Side key", "side button|side key|assistant button|default assistant|digital assistant|כפתור צד"},
	{"Look > Design", "", "design|style|glass|עיצוב"},
	{"Look > Theme", "", "theme|dark mode|light mode|מצב כהה|ערכת נושא"},
	{"Look > Theme", "Accent colour", "accent|accent color|color|colour|wallpaper|צבע"},
	{"Look > Pixel character", "", "character|pixel character|accessory|accessories|app icon|icon|דמות|אייקון"},
	{"Developer options (App updates) > App update", "Check for updates", "update|updates|new version|changelog|עדכון|עדכונים"},
	{"Developer options (App updates) > Fresh start", "Reset app data", "reset|fresh start|delete all data|איפוס"},
	{"Developer options", "Debug logs", "debug|log|logs|self test|selftest"},
	{"Developer options", "Gateway connection", "gateway|backend address|backend key"},
}

var (
	whereWords  = []string{"where", "איפה", "היכן"}
	howWords    = []string{"how do i", "how can i", "how to", "איך"}
	changeWords = []string{"change", "turn on", "turn off", "switch", "hide", "disable", "enable", "set", "choose", "pick", "להחליף", "לשנות", "להסתיר", "לכבות", "להפעיל", "מחליף", "משנים", "מסתירים", "מכבים"}
	namedWords  = []string{"setting", "settings", "option", "preferences", "toggle", "הגדרה", "ההגדרה", "הגדרות", "ההגדרות", "כפתור", "הכפתור"}
)

// words lowercases, drops punctuation and pads with spaces, so phrases match on whole words.
// A plural "s" and the Hebrew "the" are dropped from both sides of the comparison.
func words(s string) string {
	f := strings.FieldsFunc(strings.ToLower(s), func(r rune) bool { return !unicode.IsLetter(r) && !unicode.IsDigit(r) })
	for i, w := range f {
		if len(w) > 3 && strings.HasSuffix(w, "s") {
			f[i] = strings.TrimSuffix(w, "s")
		} else if strings.HasPrefix(w, "ה") && len([]rune(w)) > 3 {
			f[i] = strings.TrimPrefix(w, "ה")
		}
	}
	return " " + strings.Join(f, " ") + " "
}

func hasAny(text string, list []string) bool {
	for _, w := range list {
		if strings.Contains(text, words(w)) {
			return true
		}
	}
	return false
}

// settingReply answers "where is the setting for X" without a model, so it works offline.
func settingReply(text string) (string, bool) {
	t := words(text)
	if len(strings.Fields(t)) > 16 {
		return "", false
	}
	named := hasAny(t, namedWords)
	asked := hasAny(t, whereWords) && (named || hasAny(t, changeWords))
	asked = asked || (hasAny(t, howWords) && (named || hasAny(t, changeWords)))
	if !asked {
		return "", false
	}
	best, found := 0, []setting{}
	for _, s := range settingsMap {
		score := 0
		for _, w := range strings.Split(s.words, "|") {
			if p := words(w); len(p) > score && strings.Contains(t, p) {
				score = len(p)
			}
		}
		if score > best {
			best, found = score, []setting{s}
		} else if score == best && score > 0 {
			found = append(found, s)
		}
	}
	if len(found) == 0 {
		return "", false
	}
	lines := make([]string, 0, len(found))
	for _, s := range found {
		line := "Preferences > " + s.section
		if s.label != "" {
			line += " > \"" + s.label + "\""
		}
		lines = append(lines, line)
	}
	return strings.Join(lines, "\n"), true
}
