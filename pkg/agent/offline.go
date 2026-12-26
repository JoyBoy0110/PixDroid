package agent

import (
	"fmt"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"
	"unicode"
)

// The offline command engine is the fail-safe for the moment when no model can answer (no tokens left,
// no internet, every provider down). It understands a small set of direct phone commands in English and
// Hebrew with plain rules, runs them through the same android tool the model would use, and costs nothing.
// It is only used after every model has failed, never instead of one.

type offlinePlan struct {
	Kind string                 // time, date, math, android, call, app, calendar
	Args map[string]interface{} // android tool arguments
	Alt  map[string]interface{} // second try (call by the other spelling of the name)
	What string                 // action label for the confirmation
	Name string                 // contact, app, destination, duration or time shown in the confirmation
	Day  int                    // calendar: 0 today, 1 tomorrow
	He   bool                   // answer in Hebrew
}

func hasHebrew(s string) bool {
	for _, r := range s {
		if unicode.Is(unicode.Hebrew, r) {
			return true
		}
	}
	return false
}

var (
	reNoise   = regexp.MustCompile(`[,!?;]+`)
	reSpaces  = regexp.MustCompile(`\s+`)
	numWordsE = map[string]int{"a": 1, "an": 1, "one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6, "seven": 7, "eight": 8, "nine": 9, "ten": 10,
		"fifteen": 15, "twenty": 20, "thirty": 30, "forty five": 45, "forty-five": 45, "sixty": 60}
	numWordsH = map[string]int{"אחת": 1, "אחד": 1, "שתי": 2, "שתיים": 2, "שניים": 2, "שלוש": 3, "שלושה": 3, "ארבע": 4, "ארבעה": 4, "חמש": 5, "חמישה": 5,
		"שש": 6, "שישה": 6, "שבע": 7, "שבעה": 7, "שמונה": 8, "תשע": 9, "תשעה": 9, "עשר": 10, "עשרה": 10, "חמש עשרה": 15, "עשרים": 20, "שלושים": 30}
	reNum          = regexp.MustCompile(`\d+(?:\.\d+)?`)
	reDuration     *regexp.Regexp
	reLeadDuration *regexp.Regexp
	reClock        *regexp.Regexp
)

func init() {
	words := map[string]int{}
	for k, v := range numWordsE {
		words[k] = v
	}
	for k, v := range numWordsH {
		words[k] = v
	}
	keys := make([]string, 0, len(words))
	for k := range words {
		keys = append(keys, regexp.QuoteMeta(k))
	}
	sort.Slice(keys, func(i, j int) bool { return len(keys[i]) > len(keys[j]) })
	alt := strings.Join(keys, "|")
	reDuration = regexp.MustCompile(`(\d+(?:\.\d+)?|` + alt + `)\s*-?\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?|שניות|שנייה|שניה|דקות|דקה|שעות|שעה)`)
	// a duration at the very start of a phrase: "two minutes to ...", "half an hour", "1 hour and ..."
	reLeadDuration = regexp.MustCompile(`^(?:(?:about|around|another)\s+)?(?:half an hour|half hour|quarter of an hour|quarter hour|חצי שעה|רבע שעה|שעתיים|דקתיים|` + reDuration.String() + `|שעה|דקה)`)
	reClock = regexp.MustCompile(`(\d{1,2})(?:[:.](\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?`)
}

// offlineNorm lowercases, removes polite filler and collapses spaces so the rules see the bare command.
func offlineNorm(s string) string {
	s = strings.ToLower(strings.TrimSpace(s))
	s = strings.NewReplacer("’", "'", "‘", "'", "“", "\"", "”", "\"", "׳", "'", "״", "\"", "־", "-", "–", "-").Replace(s)
	s = reNoise.ReplaceAllString(s, " ")
	s = strings.TrimRight(s, ". ")
	s = reSpaces.ReplaceAllString(s, " ")
	fillers := []string{"hey pix ", "ok pix ", "pix ", "please ", "can you ", "could you ", "would you ", "will you ", "i want you to ", "i need you to ", "just ",
		"פיקס ", "בבקשה ", "תוכל ", "תוכלי ", "אפשר ", "נא ", "רק "}
	for changed := true; changed; {
		changed = false
		for _, f := range fillers {
			if strings.HasPrefix(s, f) {
				s = strings.TrimPrefix(s, f)
				changed = true
			}
		}
	}
	s = strings.TrimSuffix(s, " please")
	s = strings.TrimSuffix(s, " בבקשה")
	return strings.TrimSpace(s)
}

func containsAny(s string, words ...string) bool {
	for _, w := range words {
		if strings.Contains(s, w) {
			return true
		}
	}
	return false
}

func wordNumber(s string) (int, bool) {
	if n, err := strconv.Atoi(s); err == nil {
		return n, true
	}
	if n, ok := numWordsE[s]; ok {
		return n, true
	}
	n, ok := numWordsH[s]
	return n, ok
}

var reQuestion = regexp.MustCompile(`^(?:what|why|who|how|when|where|which|is|are|am|was|were|did|does|do i|do you|has|have|should|explain|tell|define|describe|למה|מי|איך|מתי|איפה|האם|מה)(?:'s)?(?: |$)`)

// hasWord reports whether s holds one of the words as a whole word ("off" is not in "coffee").
func hasWord(s string, words ...string) bool {
	padded := " " + s + " "
	for _, w := range words {
		if strings.Contains(padded, " "+w+" ") {
			return true
		}
	}
	return false
}

func oneOf(t, core string, options ...string) bool {
	for _, o := range options {
		if t == o || core == o {
			return true
		}
	}
	return false
}

// parseDuration reads "5 minutes", "an hour", "חצי שעה", "שעתיים" and similar into seconds.
func parseDuration(t string) (int, bool) {
	switch {
	case containsAny(t, "half an hour", "half hour", "חצי שעה"):
		return 1800, true
	case containsAny(t, "quarter of an hour", "quarter hour", "רבע שעה"):
		return 900, true
	case strings.Contains(t, "שעתיים"):
		return 7200, true
	case strings.Contains(t, "דקתיים"):
		return 120, true
	}
	if m := reDuration.FindStringSubmatch(t); m != nil {
		var n float64
		if f, err := strconv.ParseFloat(m[1], 64); err == nil {
			n = f
		} else if w, ok := wordNumber(m[1]); ok {
			n = float64(w)
		} else {
			return 0, false
		}
		unit := m[2]
		switch {
		case strings.HasPrefix(unit, "sec"), strings.HasPrefix(unit, "שני"):
			return int(n), n > 0
		case strings.HasPrefix(unit, "min"), strings.HasPrefix(unit, "דק"):
			return int(n * 60), n > 0
		default:
			return int(n * 3600), n > 0
		}
	}
	// "timer for an hour" in Hebrew is just "שעה".
	if strings.Contains(t, " שעה") || strings.HasSuffix(t, "שעה") {
		return 3600, true
	}
	if strings.Contains(t, " דקה") || strings.HasSuffix(t, "דקה") {
		return 60, true
	}
	return 0, false
}

// parseClock reads "7", "7:30", "7 pm", "19:05" (Hebrew "בערב" counts as pm).
func parseClock(t string) (int, int, bool) {
	m := reClock.FindStringSubmatch(t)
	if m == nil {
		return 0, 0, false
	}
	h, _ := strconv.Atoi(m[1])
	min := 0
	if m[2] != "" {
		min, _ = strconv.Atoi(m[2])
	}
	suffix := strings.ReplaceAll(strings.ReplaceAll(m[3], ".", ""), " ", "")
	switch {
	case suffix == "pm" && h < 12:
		h += 12
	case suffix == "am" && h == 12:
		h = 0
	case suffix == "" && h < 12 && containsAny(t, "בערב", "אחר הצהריים", "אחרי הצהריים", "בצהריים", "tonight", "this evening"):
		h += 12
	}
	if h > 23 || min > 59 {
		return 0, 0, false
	}
	return h, min, true
}

// stripHeLamed drops the Hebrew "to" prefix glued to a name ("ליבנה" -> "יבנה"), keeping short words whole.
func stripHeLamed(s string) string {
	r := []rune(s)
	if len(r) > 3 && r[0] == 'ל' {
		return string(r[1:])
	}
	return s
}

var heAppNames = map[string]string{
	"יוטיוב": "youtube", "וואטסאפ": "whatsapp", "ווטסאפ": "whatsapp", "וואטסאפ ": "whatsapp", "גימייל": "gmail", "ג'ימייל": "gmail", "כרום": "chrome",
	"מפות": "maps", "ווייז": "waze", "טלגרם": "telegram", "ספוטיפיי": "spotify", "מצלמה": "camera", "הגדרות": "settings", "שעון": "clock",
	"יומן": "calendar", "מחשבון": "calculator", "גלריה": "gallery", "אינסטגרם": "instagram", "פייסבוק": "facebook", "נטפליקס": "netflix",
	"טיקטוק": "tiktok", "טלפון": "phone", "הודעות": "messages", "אנשי קשר": "contacts", "תמונות": "photos", "דרייב": "drive",
}

func isPhoneNumber(s string) bool {
	digits := 0
	for _, r := range s {
		switch {
		case unicode.IsDigit(r):
			digits++
		case r == '+' || r == '-' || r == ' ' || r == '(' || r == ')':
		default:
			return false
		}
	}
	return digits >= 3
}

var (
	reCallEn  = regexp.MustCompile(`^(?:call|phone|ring|dial)\s+(.+)$`)
	reCallHe  = regexp.MustCompile(`^(?:תתקשר|התקשר|תתקשרי|התקשרי|תחייג|חייג|תצלצל|צלצל)\s+(?:אל\s+)?(.+)$`)
	reNavEn   = regexp.MustCompile(`^(?:navigate|navigation|directions?|take me|drive me|get me directions?)\s+(?:to\s+)?(.+)$`)
	reNavHe   = regexp.MustCompile(`^(?:נווט|תנווט|ניווט|קח אותי|תיקח אותי|תיקח|הובל אותי)\s+(?:אל\s+)?(.+)$`)
	reOpenEn  = regexp.MustCompile(`^(?:open|launch|start|run)\s+(?:the\s+|my\s+)?(.+?)(?:\s+app)?$`)
	reOpenHe  = regexp.MustCompile(`^(?:פתח|תפתח|הפעל|תפעיל|הרץ|תריץ)\s+(?:את\s+)?(.+?)(?:\s+אפליקציה)?$`)
	rePlayEn  = regexp.MustCompile(`^play\s+(.+)$`)
	rePlayHe  = regexp.MustCompile(`^(?:נגן|תנגן|השמע|תשמיע)\s+(.+)$`)
	genericMu = map[string]bool{"music": true, "some music": true, "a song": true, "song": true, "something": true, "מוזיקה": true, "שיר": true, "משהו": true, "את המוזיקה": true}
)

// parseOffline turns a short direct command into a plan. It returns false for anything it is not sure about,
// so conversation is never guessed at.
func parseOffline(text string, now time.Time) (offlinePlan, bool) {
	raw := strings.TrimSpace(text)
	if raw == "" {
		return offlinePlan{}, false
	}
	t := offlineNorm(raw)
	if t == "" || len(strings.Fields(t)) > 14 {
		return offlinePlan{}, false
	}
	he := hasHebrew(t)
	android := func(what, name string, args map[string]interface{}) (offlinePlan, bool) {
		args["action"] = what
		return offlinePlan{Kind: "android", Args: args, What: what, Name: name, He: he}, true
	}
	on := !hasWord(t, "off", "disable") && !containsAny(t, "כבה", "תכבה", "כיבוי", "סגור", "תסגור", "בטל")

	// Time and date are answered locally.
	// The whole sentence must be the question: "what time is it in tokyo" is the model's.
	core := t
	for _, suf := range []string{" today", " right now", " now", " עכשיו", " היום"} {
		core = strings.TrimSuffix(core, suf)
	}
	switch {
	case oneOf(t, core, "what time is it", "what's the time", "what is the time", "current time", "time now", "מה השעה", "כמה השעה", "איזו שעה"):
		return offlinePlan{Kind: "time", He: he}, true
	case oneOf(t, core, "what's the date", "what is the date", "what day is it", "today's date", "what's today", "מה התאריך", "איזה יום היום", "איזה תאריך", "מה היום", "מה התאריך היום"):
		return offlinePlan{Kind: "date", He: he}, true
	}

	// Arithmetic is computed here.
	if ans, ok := parseMath(t); ok {
		return offlinePlan{Kind: "math", Name: ans, He: he}, true
	}

	// Reminders ("remind me to call mom at 5 pm").
	if rp, ok := parseReminder(t, now); ok {
		rp.He = he
		return rp, true
	}

	// A question ("why is my phone silent") or two requests in one sentence are never guessed at.
	calendarAsk := containsAny(t, "today", "tomorrow", "היום", "מחר") &&
		containsAny(t, "schedule", "calendar", "agenda", "events", "meetings", "what do i have", "what have i got", "what's on", "יומן", "אירועים", "פגישות", "מה יש לי", "לוז", "לו\"ז", "מה מתוכנן")
	if !calendarAsk && (reQuestion.MatchString(t) || hasWord(t, "and", "then") || hasWord(t, "delete", "remove")) {
		return offlinePlan{}, false
	}

	// Flashlight.
	if containsAny(t, "flashlight", "flash light", "torch", "פנס", "פלאש") {
		return android("flashlight", "", map[string]interface{}{"enabled": on})
	}

	// Timer.
	if containsAny(t, "timer", "טיימר", "countdown", "ספירה לאחור") {
		if hasWord(t, "cancel", "stop", "dismiss", "off") || containsAny(t, "בטל", "הפסק", "כבה") {
			return offlinePlan{}, false
		}
		if secs, ok := parseDuration(t); ok && secs >= 1 && secs <= 86400 {
			return android("set_timer", fmtDuration(secs, he), map[string]interface{}{"duration_seconds": secs})
		}
		return offlinePlan{}, false
	}

	// Alarm (an alarm "in 10 minutes" is a timer).
	if containsAny(t, "alarm", "wake me", "wake up", "שעון מעורר", "מעורר", "תעיר", "העיר", "השכם", "השכמה") {
		if hasWord(t, "off", "cancel", "dismiss", "stop") || containsAny(t, "כבה", "בטל", "הפסק") {
			return android("dismiss_alarm", "", map[string]interface{}{})
		}
		if secs, ok := parseDuration(t); ok && containsAny(t, " in ", " בעוד ", "בעוד") {
			return android("set_timer", fmtDuration(secs, he), map[string]interface{}{"duration_seconds": secs})
		}
		if h, m, ok := parseClock(t); ok {
			return android("set_alarm", fmt.Sprintf("%02d:%02d", h, m), map[string]interface{}{"hour": h, "minute": m})
		}
		return offlinePlan{}, false
	}

	// Do not disturb, then ringer mode.
	if hasWord(t, "dnd") || containsAny(t, "do not disturb", "don't disturb", "נא לא להפריע", "אל תפריע", "לא להפריע") {
		return android("set_dnd", "", map[string]interface{}{"enabled": on})
	}
	switch {
	case containsAny(t, "silent mode", "silence the phone", "silence phone", "mute the phone", "mute phone", "מצב שקט", "השתק", "תשתיק", "שקט בטלפון"):
		return android("set_ringer_mode", "silent", map[string]interface{}{"mode": "silent"})
	case containsAny(t, "vibrate", "ויברציה", "רטט"):
		return android("set_ringer_mode", "vibrate", map[string]interface{}{"mode": "vibrate"})
	case containsAny(t, "normal mode", "ring mode", "unmute", "sound on", "מצב רגיל", "בטל השתקה", "מצב צלצול"):
		return android("set_ringer_mode", "normal", map[string]interface{}{"mode": "normal"})
	}

	// Music.
	if m := rePlayEn.FindStringSubmatch(t); m != nil && !genericMu[m[1]] && !strings.HasPrefix(m[1], "the music") {
		return android("play_music_search", m[1], map[string]interface{}{"query": m[1]})
	}
	if m := rePlayHe.FindStringSubmatch(t); m != nil && !genericMu[m[1]] {
		return android("play_music_search", m[1], map[string]interface{}{"query": m[1]})
	}
	short := len(strings.Fields(t)) <= 4
	switch {
	case containsAny(t, "next song", "next track", "skip", "שיר הבא", "השיר הבא", "דלג") || (short && (t == "next" || t == "הבא")):
		return android("media_next", "", map[string]interface{}{})
	case containsAny(t, "previous song", "previous track", "last song", "go back a song", "שיר קודם", "השיר הקודם", "שיר הקודם") || (short && (t == "previous" || t == "הקודם")):
		return android("media_previous", "", map[string]interface{}{})
	case containsAny(t, "pause", "stop the music", "stop music", "stop playing", "השהה", "תשהה", "עצור מוזיקה", "תעצור את המוזיקה", "תעצור מוזיקה", "הפסק מוזיקה", "תפסיק מוזיקה", "תפסיק לנגן"):
		return android("media_play_pause", "", map[string]interface{}{"mode": "pause"})
	case containsAny(t, "resume", "continue music", "play music", "play the music", "play something", "המשך", "תמשיך", "נגן מוזיקה", "תנגן מוזיקה", "תנגן משהו") || t == "play" || t == "נגן" || t == "תנגן":
		return android("media_play_pause", "", map[string]interface{}{"mode": "play"})
	}

	// Calendar.
	if calendarAsk {
		day := 0
		if containsAny(t, "tomorrow", "מחר") {
			day = 1
		}
		return offlinePlan{Kind: "calendar", Day: day, He: he}, true
	}

	// Calls, navigation, apps.
	if m := reCallEn.FindStringSubmatch(t); m != nil {
		return callPlan(m[1], he), true
	}
	if m := reCallHe.FindStringSubmatch(t); m != nil {
		return callPlan(m[1], true), true
	}
	if m := reNavEn.FindStringSubmatch(t); m != nil {
		return android("navigate", m[1], map[string]interface{}{"destination": m[1]})
	}
	if m := reNavHe.FindStringSubmatch(t); m != nil {
		dest := stripHeLamed(m[1])
		return android("navigate", dest, map[string]interface{}{"destination": dest})
	}
	var appName string
	if m := reOpenEn.FindStringSubmatch(t); m != nil {
		appName = m[1]
	} else if m := reOpenHe.FindStringSubmatch(t); m != nil {
		appName = m[1]
	}
	if appName != "" {
		if en, ok := heAppNames[appName]; ok {
			appName = en
		}
		return offlinePlan{Kind: "app", Name: appName, He: he}, true
	}
	return offlinePlan{}, false
}

func callPlan(name string, he bool) offlinePlan {
	name = strings.TrimSpace(name)
	if isPhoneNumber(name) {
		return offlinePlan{Kind: "call", Args: map[string]interface{}{"action": "call", "phone_number": name}, Name: name, He: he}
	}
	p := offlinePlan{Kind: "call", Name: name, He: he}
	if he {
		// "תתקשר לאבא" glues ל to the name, but a name that really starts with ל must still work: try both.
		stripped := stripHeLamed(name)
		p.Args = map[string]interface{}{"action": "call", "contact_name": stripped}
		if stripped != name {
			p.Alt = map[string]interface{}{"action": "call", "contact_name": name}
		}
		p.Name = stripped
		return p
	}
	p.Args = map[string]interface{}{"action": "call", "contact_name": name}
	return p
}

func fmtDuration(secs int, he bool) string {
	switch {
	case secs%3600 == 0:
		h := secs / 3600
		if he {
			if h == 1 {
				return "שעה"
			}
			return fmt.Sprintf("%d שעות", h)
		}
		if h == 1 {
			return "1 hour"
		}
		return fmt.Sprintf("%d hours", h)
	case secs%60 == 0:
		m := secs / 60
		if he {
			if m == 1 {
				return "דקה"
			}
			return fmt.Sprintf("%d דקות", m)
		}
		if m == 1 {
			return "1 minute"
		}
		return fmt.Sprintf("%d minutes", m)
	}
	if he {
		return fmt.Sprintf("%d שניות", secs)
	}
	return fmt.Sprintf("%d seconds", secs)
}

var (
	heWeekdays = []string{"ראשון", "שני", "שלישי", "רביעי", "חמישי", "שישי", "שבת"}
	heMonths   = []string{"בינואר", "בפברואר", "במרץ", "באפריל", "במאי", "ביוני", "ביולי", "באוגוסט", "בספטמבר", "באוקטובר", "בנובמבר", "בדצמבר"}
)

// offlineConfirm is the sentence shown after a command worked.
func offlineConfirm(p offlinePlan) string {
	if p.Kind == "math" {
		if p.He {
			return "התוצאה היא " + p.Name + "."
		}
		return "The answer is " + p.Name + "."
	}
	if p.He {
		switch p.What {
		case "set_reminder":
			return "תזכורת הוגדרה: " + p.Name + "."
		case "set_timer":
			return "טיימר הוגדר ל" + p.Name + "."
		case "set_alarm":
			return "שעון מעורר הוגדר ל-" + p.Name + "."
		case "dismiss_alarm":
			return "השעון המעורר כובה."
		case "flashlight":
			if p.Args["enabled"] == true {
				return "הפנס הודלק."
			}
			return "הפנס כבה."
		case "set_dnd":
			if p.Args["enabled"] == true {
				return "מצב נא לא להפריע הופעל."
			}
			return "מצב נא לא להפריע כבה."
		case "set_ringer_mode":
			return map[string]string{"silent": "הטלפון במצב שקט.", "vibrate": "הטלפון במצב רטט.", "normal": "הטלפון במצב רגיל."}[p.Name]
		case "media_next":
			return "עובר לשיר הבא."
		case "media_previous":
			return "חוזר לשיר הקודם."
		case "media_play_pause":
			if p.Args["mode"] == "pause" {
				return "המוזיקה הושהתה."
			}
			return "ממשיך לנגן."
		case "play_music_search":
			return "מחפש " + p.Name + "."
		case "navigate":
			return "מנווט אל " + p.Name + "."
		}
		switch p.Kind {
		case "call":
			return "מתקשר אל " + p.Name + "."
		case "app":
			return "פותח " + p.Name + "."
		}
		return "בוצע."
	}
	switch p.What {
	case "set_reminder":
		if p.Name == "Reminder" {
			return "Reminder set."
		}
		return "Reminder set: " + p.Name + "."
	case "set_timer":
		return "Timer set for " + p.Name + "."
	case "set_alarm":
		return "Alarm set for " + p.Name + "."
	case "dismiss_alarm":
		return "Alarm dismissed."
	case "flashlight":
		if p.Args["enabled"] == true {
			return "Flashlight on."
		}
		return "Flashlight off."
	case "set_dnd":
		if p.Args["enabled"] == true {
			return "Do not disturb is on."
		}
		return "Do not disturb is off."
	case "set_ringer_mode":
		return "Phone is on " + p.Name + "."
	case "media_next":
		return "Skipping to the next song."
	case "media_previous":
		return "Going back a song."
	case "media_play_pause":
		if p.Args["mode"] == "pause" {
			return "Music paused."
		}
		return "Playing."
	case "play_music_search":
		return "Searching for " + p.Name + "."
	case "navigate":
		return "Navigating to " + p.Name + "."
	}
	switch p.Kind {
	case "call":
		return "Calling " + p.Name + "."
	case "app":
		return "Opening " + p.Name + "."
	}
	return "Done."
}

func offlineFailed(he bool) string {
	if he {
		return "לא הצלחתי לבצע את זה."
	}
	return "I couldn't do that."
}

func offlineTime(now time.Time, he bool) string {
	if he {
		return "השעה " + now.Format("15:04") + "."
	}
	return "It's " + now.Format("15:04") + "."
}

func offlineDate(now time.Time, he bool) string {
	if he {
		return fmt.Sprintf("היום יום %s, %d %s.", heWeekdays[now.Weekday()], now.Day(), heMonths[now.Month()-1])
	}
	return now.Format("Monday, January 2") + "."
}

// offlineEvents says what is on a day in words, in English or Hebrew.
func offlineEvents(events []cardEvent, day int, he bool) string {
	if !he {
		if len(events) == 0 {
			if day == 1 {
				return "Nothing on your calendar tomorrow."
			}
			return "Nothing on your calendar today."
		}
		return spokenEvents("en", events)
	}
	when := "היום"
	if day == 1 {
		when = "מחר"
	}
	if len(events) == 0 {
		return "אין לך אירועים " + when + "."
	}
	var sb strings.Builder
	if len(events) == 1 {
		fmt.Fprintf(&sb, "יש לך אירוע אחד %s. ", when)
	} else {
		fmt.Fprintf(&sb, "יש לך %d אירועים %s. ", len(events), when)
	}
	shown := events
	if len(shown) > maxSpokenEvents {
		shown = shown[:maxSpokenEvents]
	}
	for _, e := range shown {
		sb.WriteString(e.Title)
		if e.AllDay {
			sb.WriteString(", כל היום. ")
			continue
		}
		if st, err := time.Parse("2006-01-02T15:04:05", e.Start); err == nil {
			sb.WriteString(", ב-" + st.Format("15:04"))
		}
		sb.WriteString(". ")
	}
	if more := len(events) - len(shown); more > 0 {
		fmt.Fprintf(&sb, "ועוד %d.", more)
	}
	return strings.TrimSpace(sb.String())
}

// pickLaunchable chooses the app to open from the search_apps result: an exact name first, then the shortest name.
func pickLaunchable(result, query string) (pkg, label string, ok bool) {
	q := strings.ToLower(query)
	bestScore := 1 << 30
	for _, line := range strings.Split(result, "\n") {
		if !strings.Contains(line, "[launchable]") {
			continue
		}
		open := strings.LastIndex(line, " (")
		closeP := strings.Index(line, ")")
		if open < 0 || closeP < open {
			continue
		}
		l := line[:open]
		p := line[open+2 : closeP]
		score := len(l)
		if strings.EqualFold(l, q) {
			score = -1
		}
		if score < bestScore {
			bestScore, pkg, label, ok = score, p, l, true
		}
	}
	return
}
