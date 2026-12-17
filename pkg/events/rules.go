package events

import (
	"regexp"
	"strconv"
	"strings"
	"time"
)

// Rules is the offline extractor: no model, so it also works when the providers are rate limited.
// It only answers when the text holds a concrete date ("tomorrow", a weekday, 18/12/2026, מחר, יום שישי).
// A time of day makes it a timed event; without one it is an all-day event.
func Rules(text string, now time.Time) Event {
	day, ok := ruleDate(text, now)
	if !ok {
		return Event{}
	}
	ev := Event{IsEvent: true, Title: ruleTitle(text), Location: ruleLocation(text)}
	if h, m, ok := ruleTime(text); ok {
		start := time.Date(day.Year(), day.Month(), day.Day(), h, m, 0, 0, time.Local)
		ev.Start = start.Format("2006-01-02T15:04")
		ev.End = start.Add(time.Hour).Format("2006-01-02T15:04")
	} else {
		ev.Start = day.Format("2006-01-02") + "T00:00"
		ev.AllDay = true
	}
	ev.Details = ruleDetails(text)
	return ev
}

var (
	reNumDate = regexp.MustCompile(`\b(\d{1,2})[./-](\d{1,2})[./-](\d{4}|\d{2})\b`)
	reISODate = regexp.MustCompile(`\b(\d{4})-(\d{2})-(\d{2})\b`)
	reClock   = regexp.MustCompile(`\b([01]?\d|2[0-3]):([0-5]\d)\b`)
	reAmPm    = regexp.MustCompile(`(?i)\b(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*([ap])\.?m\b`)
	reAtHour  = regexp.MustCompile(`(?i)(?:\bat|בשעה|ב-|ב־)\s*(\d{1,2})\b`)
)

var weekdays = []struct {
	names []string
	day   time.Weekday
}{
	{[]string{"sunday", "יום ראשון", "ראשון"}, time.Sunday},
	{[]string{"monday", "יום שני", "שני"}, time.Monday},
	{[]string{"tuesday", "יום שלישי", "שלישי"}, time.Tuesday},
	{[]string{"wednesday", "יום רביעי", "רביעי"}, time.Wednesday},
	{[]string{"thursday", "יום חמישי", "חמישי"}, time.Thursday},
	{[]string{"friday", "יום שישי", "שישי"}, time.Friday},
	{[]string{"saturday", "יום שבת", "שבת"}, time.Saturday},
}

func ruleDate(text string, now time.Time) (time.Time, bool) {
	today := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, time.Local)
	low := strings.ToLower(text)
	if m := reISODate.FindStringSubmatch(low); m != nil {
		y, _ := strconv.Atoi(m[1])
		mo, _ := strconv.Atoi(m[2])
		d, _ := strconv.Atoi(m[3])
		if t, ok := mkDate(y, mo, d); ok {
			return t, true
		}
	}
	if m := reNumDate.FindStringSubmatch(low); m != nil {
		d, _ := strconv.Atoi(m[1])
		mo, _ := strconv.Atoi(m[2])
		y, _ := strconv.Atoi(m[3])
		if y < 100 {
			y += 2000
		}
		if t, ok := mkDate(y, mo, d); ok {
			return t, true
		}
	}
	switch {
	case strings.Contains(low, "day after tomorrow") || strings.Contains(low, "מחרתיים"):
		return today.AddDate(0, 0, 2), true
	case strings.Contains(low, "tomorrow") || strings.Contains(low, "מחר"):
		return today.AddDate(0, 0, 1), true
	case containsWord(low, "today") || strings.Contains(low, "היום"):
		return today, true
	}
	for _, w := range weekdays {
		for _, n := range w.names {
			if strings.Contains(low, n) {
				delta := (int(w.day) - int(today.Weekday()) + 7) % 7
				if delta == 0 {
					delta = 7
				}
				return today.AddDate(0, 0, delta), true
			}
		}
	}
	return time.Time{}, false
}

func containsWord(s, w string) bool {
	return regexp.MustCompile(`\b` + regexp.QuoteMeta(w) + `\b`).MatchString(s)
}

func mkDate(y, m, d int) (time.Time, bool) {
	t := time.Date(y, time.Month(m), d, 0, 0, 0, 0, time.Local)
	return t, m >= 1 && m <= 12 && d >= 1 && t.Day() == d
}

func ruleTime(text string) (int, int, bool) {
	if m := reAmPm.FindStringSubmatch(text); m != nil {
		h, _ := strconv.Atoi(m[1])
		min := 0
		if m[2] != "" {
			min, _ = strconv.Atoi(m[2])
		}
		pm := strings.EqualFold(m[3], "p")
		if h == 12 {
			h = 0
		}
		if pm {
			h += 12
		}
		return h, min, true
	}
	// Strip dates first so 18.12 or 12/2026 is not read as a clock.
	clean := reNumDate.ReplaceAllString(text, " ")
	clean = reISODate.ReplaceAllString(clean, " ")
	if m := reClock.FindStringSubmatch(clean); m != nil {
		h, _ := strconv.Atoi(m[1])
		min, _ := strconv.Atoi(m[2])
		return h, min, true
	}
	if m := reAtHour.FindStringSubmatch(clean); m != nil {
		h, _ := strconv.Atoi(m[1])
		if h >= 1 && h <= 6 { // "at 5" in a message means the afternoon
			h += 12
		}
		if h <= 23 {
			return h, 0, true
		}
	}
	return 0, 0, false
}

var titleLabels = regexp.MustCompile(`(?im)^\s*(?:שם הסרט|הסרט|סרט|הצגה|מופע|movie|film|show|event)\s*[:\-]\s*(.+)$`)

func ruleTitle(text string) string {
	if m := titleLabels.FindStringSubmatch(text); m != nil {
		return strings.TrimSpace(m[1])
	}
	low := strings.ToLower(text)
	kinds := []struct{ key, title string }{
		{"meeting", "Meeting"}, {"appointment", "Appointment"}, {"flight", "Flight"}, {"reservation", "Reservation"},
		{"ticket", "Ticket"}, {"concert", "Concert"}, {"פגישה", "פגישה"}, {"תור", "תור"}, {"טיסה", "טיסה"},
		{"כרטיס", "כרטיס"}, {"הצגה", "הצגה"}, {"הזמנה", "הזמנה"}, {"booking", "Booking"}, {"event", "Event"},
	}
	for _, k := range kinds {
		if strings.Contains(low, k.key) {
			return k.title
		}
	}
	return "Event"
}

var reLocLabel = regexp.MustCompile(`(?im)^\s*(?:location|where|venue|place|מיקום|כתובת|מקום)\s*[:\-]\s*(.+)$`)
var reCinema = regexp.MustCompile(`(סינמה סיטי|יס פלאנט|לב סינמה|הוט סינמה|Cinema City|Yes Planet|Lev Cinemas?)\s*([^\n\r,|]{0,30})`)

func ruleLocation(text string) string {
	if m := reLocLabel.FindStringSubmatch(text); m != nil {
		return strings.TrimSpace(m[1])
	}
	if m := reCinema.FindStringSubmatch(text); m != nil {
		return strings.TrimSpace(m[1] + " " + m[2])
	}
	return ""
}

var reDetail = regexp.MustCompile(`(?im)^\s*((?:אולם|שורה|מושב|כיסא|מספר הזמנה|הזמנה מספר|hall|row|seat|order(?: number| no\.?)?|booking(?: ref| reference)?|confirmation(?: number| code)?)\s*[:#\-]?\s*[\w\-]+.*)$`)

func ruleDetails(text string) string {
	var out []string
	for _, m := range reDetail.FindAllStringSubmatch(text, 6) {
		out = append(out, strings.TrimSpace(m[1]))
	}
	return strings.Join(out, "\n")
}
