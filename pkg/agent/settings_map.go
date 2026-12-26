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
	{"Assistant > Wake-up names", "Hide the background service notification", "backend notification|background notification|service notification|background service|התראת הרקע|התראת שרת|התראה של הרקע"},
	{"Assistant > Wake-up names", "Hide the listening notification", "listening notification|mic notification|microphone notification|wake notification|התראת ההאזנה"},
	{"Assistant > Wake-up names", "Run without notifications (test)", "listen without notification|without a notification|without notifications"},
	{"Assistant > Wake-up names", "Listen for my names", "wake word|wake name|wake up name|my names|hey pix|מילת הפעלה|שם ההפעלה"},
	{"Assistant > Wake-up names", "Engine", "wake engine|wake up engine"},
	{"Assistant > Offline languages", "", "offline language|offline model|שפה לא מקוונת"},
	{"Assistant > Personality", "", "personality|how you talk|tone|אישיות"},
	{"Assistant > General model", "", "model|general model|api key|provider|מודל|מפתח"},
	{"Assistant > General model", "Automatic swap", "automatic swap|model swap|swap models"},
	{"Assistant > General model > Model list file", "", "export models|import models|model list|model file"},
	{"Assistant > General model", "Vision: this model reads pictures", "vision model|picture model|image model|מודל ראייה"},
	{"Assistant > Voice", "", "voice|speech speed|speed|pitch|tts|text to speech|קול|הקראה"},
	{"Assistant > Assistant modes", "", "assistant mode|modes|driving mode|workout mode|מצב נהיגה|מצבים"},
	{"Assistant > Memory", "", "memory|what you remember|זיכרון"},
	{"Chat > Assistant overlay", "Look", "overlay|chat panel|overlay look|חלון העוזר"},
	{"Chat > Assistant overlay", "Microphone", "tap to talk|keep listening|overlay microphone"},
	{"Chat > Assistant overlay", "Read answers aloud", "read aloud|answers aloud|replies aloud|speak replies|stop talking|הקראת תשובות"},
	{"Chat > Ratings", "Open ratings", "rating|rated answers|דירוג"},
	{"Chat > Daily brief delivery", "Send every day", "brief delivery|send the brief|daily review|city for weather|weather city|brief length"},
	{"Features > Daily brief", "Pop-up when I unlock my phone", "brief popup|brief pop up|unlock popup|popup"},
	{"Features > Daily brief", "What the weather card shows", "weather card|weather|air quality|pollen|מזג אוויר"},
	{"Features > Daily brief", "Ignore alerts from apps", "ignore apps|ignored apps|ignore alerts|apps in the brief"},
	{"Features > Daily brief", "", "daily brief|brief|תקציר|סיכום יומי"},
	{"Features > Tools", "", "tool|abilities|ability|turn off calls|clipboard|screen reading|כלים"},
	{"Features > Translate", "", "translate|translation|תרגום"},
	{"Features > Reminders", "", "reminder|תזכורת|תזכורות"},
	{"Features > Reminder alert", "", "reminder sound|reminder alert|reminder song|reminder look|צליל תזכורת"},
	{"Features > Routines", "", "routine|שגרה|שגרות"},
	{"Features > Email to calendar", "", "email to calendar|mail to calendar|ticket|tickets|מייל ליומן"},
	{"Defaults and storage > Calendar", "", "calendar|default calendar|calendars|יומן"},
	{"Defaults and storage > Default apps", "", "default app|default apps|alarm app|music app|navigation app|maps app|notes app|אפליקציות ברירת מחדל"},
	{"Defaults and storage > Storage folder", "", "storage folder|folder|תיקייה|אחסון"},
	{"You and accounts", "", "account|google|gmail|drive|sign out|sign in|my name|chats saved|backup|חשבון|גיבוי"},
	{"You and accounts", "Use a mail address that isn't Google", "other email|smtp|mail address|email|מייל"},
	{"Permissions > Permissions and setup", "Open setup", "permission|setup|הרשאות"},
	{"Permissions > Assistant button", "Open assistant settings", "side button|side key|assistant button|default assistant|digital assistant|כפתור צד"},
	{"Display > Design", "", "design|style|glass|עיצוב"},
	{"Display > Theme", "", "theme|dark mode|light mode|מצב כהה|ערכת נושא"},
	{"Display > Theme", "Accent colour", "accent|accent color|color|colour|wallpaper|צבע"},
	{"Display > Pixel character", "", "character|pixel character|accessory|accessories|app icon|icon|דמות|אייקון"},
	{"Developer options (App updates) > App update", "Check for updates", "update|updates|new version|changelog|עדכון|עדכונים"},
	{"Developer options (App updates) > Fresh start", "Reset app data", "reset|fresh start|delete all data|איפוס"},
	{"Developer options > Debug", "", "debug|log|logs|self test|selftest"},
	{"Developer options > Gateway connection", "", "gateway|backend address|backend key"},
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
