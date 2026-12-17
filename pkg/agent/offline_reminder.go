package agent

import (
	"regexp"
	"strings"
	"time"
)

var (
	reRemindStart = regexp.MustCompile(`^(?:remind me|תזכיר לי|תזכירי לי)\s+(?:to\s+|about\s+|that\s+)?(.+)$`)
	reSetReminder = regexp.MustCompile(`^(?:(?:can|could|will) you |please |pix |hey pix )*(?:set|create|add|make|put)\s+(?:me\s+)?(?:a\s+|an\s+|the\s+)?reminder\s*(.*)$`)
	reDurThenText = regexp.MustCompile(`^(\d+\s*(?:minutes?|mins?|hours?|hrs?))\s+(?:to|about|that)\s+(.+)$`)
	reToDuration  = regexp.MustCompile(`^to\s+(\d+\s*(?:minutes?|mins?|hours?|hrs?)\b.*)$`)
	reInClause    = regexp.MustCompile(`(?:\bin\s+|בעוד\s+)(.+)$`)
	reAtTime      = regexp.MustCompile(`(?:\bat\s+|בשעה\s+|(?:^|\s)ב-?)(\d{1,2}(?:[:.]\d{2})?\s*(?:a\.?m\.?|p\.?m\.?)?)`)
	reEvery       = regexp.MustCompile(`\b(?:every day|everyday|daily|each day)\b|כל יום`)
	reWeekdays    = regexp.MustCompile(`\b(?:every weekday|weekdays)\b|בימי חול`)
	reWeekly      = regexp.MustCompile(`\b(?:every week|weekly)\b|כל שבוע`)
)

var enDays = map[string]time.Weekday{"sunday": time.Sunday, "monday": time.Monday, "tuesday": time.Tuesday, "wednesday": time.Wednesday,
	"thursday": time.Thursday, "friday": time.Friday, "saturday": time.Saturday}
var heDays = map[string]time.Weekday{"ראשון": time.Sunday, "שני": time.Monday, "שלישי": time.Tuesday, "רביעי": time.Wednesday,
	"חמישי": time.Thursday, "שישי": time.Friday, "שבת": time.Saturday}

// parseReminder understands "remind me to X at 5 pm", "in 20 minutes", "tomorrow morning", "every day at 7:30",
// "every Friday at 4" and the same in Hebrew. It needs a clear time; without one the model has to ask.
func parseReminder(t string, now time.Time) (offlinePlan, bool) {
	t = normalizeReminderPhrase(t)
	m := reRemindStart.FindStringSubmatch(t)
	if m == nil {
		return offlinePlan{}, false
	}
	rest := m[1]
	cut := func(re *regexp.Regexp) {
		rest = strings.TrimSpace(reSpaces.ReplaceAllString(re.ReplaceAllString(rest, " "), " "))
	}

	repeat := "none"
	var weekday *time.Weekday
	switch {
	case reWeekdays.MatchString(rest):
		repeat = "weekdays"
		cut(reWeekdays)
	case reEvery.MatchString(rest):
		repeat = "daily"
		cut(reEvery)
	case reWeekly.MatchString(rest):
		repeat = "weekly"
		cut(reWeekly)
	}
	for name, d := range enDays {
		if re := regexp.MustCompile(`\b(?:every|on)\s+` + name + `\b`); re.MatchString(rest) {
			d := d
			weekday = &d
			if strings.Contains(rest, "every "+name) {
				repeat = "weekly"
			}
			cut(re)
			break
		}
	}
	if weekday == nil {
		for name, d := range heDays {
			if re := regexp.MustCompile(`(?:כל |ב|ביום )?יום ` + name); re.MatchString(rest) {
				d := d
				weekday = &d
				if strings.Contains(rest, "כל יום "+name) {
					repeat = "weekly"
				}
				cut(re)
				break
			}
		}
	}

	args := map[string]interface{}{"action": "set_reminder"}
	var text string

	if in := reInClause.FindStringSubmatchIndex(rest); in != nil {
		tail := rest[in[2]:]
		after := ""
		if sm := reDurThenText.FindStringSubmatch(tail); sm != nil { // "in 10 minutes to check the oven"
			tail, after = sm[1], sm[2]
		}
		if secs, ok := parseDuration(tail); ok && secs >= 60 {
			mins := (secs + 59) / 60
			text = strings.TrimSpace(rest[:in[0]])
			if text == "" {
				text = after
			}
			args["in_minutes"] = mins
			if repeat != "none" || weekday != nil {
				return offlinePlan{}, false
			}
			return finishReminder(args, text, repeat), true
		}
	}

	day := 0
	switch {
	case containsAny(rest, "tomorrow", "מחר"):
		day = 1
	case containsAny(rest, "today", "tonight", "היום", "הערב"):
		day = 0
	}
	hasDay := containsAny(rest, "tomorrow", "today", "tonight", "מחר", "היום", "הערב")
	hour, min, haveTime := 0, 0, false
	if tm := reAtTime.FindStringSubmatch(rest); tm != nil {
		ctx := rest
		if containsAny(ctx, "tonight", "הערב") && !strings.ContainsAny(tm[1], "ap") {
			ctx += " בערב"
		}
		if h, mm, ok := parseClock(tm[1] + " " + ctx); ok {
			hour, min, haveTime = h, mm, true
		}
		cut(reAtTime)
	} else if hasDay || weekday != nil {
		switch {
		case containsAny(rest, "morning", "בבוקר"):
			hour, haveTime = 9, true
		case containsAny(rest, "noon", "בצהריים"):
			hour, haveTime = 12, true
		case containsAny(rest, "evening", "tonight", "בערב", "הערב"):
			hour, haveTime = 19, true
		default:
			hour, haveTime = 9, true
		}
	}
	if !haveTime {
		return offlinePlan{}, false
	}
	at := time.Date(now.Year(), now.Month(), now.Day(), hour, min, 0, 0, now.Location())
	switch {
	case weekday != nil:
		days := (int(*weekday) - int(now.Weekday()) + 7) % 7
		at = at.AddDate(0, 0, days)
		if !at.After(now) {
			at = at.AddDate(0, 0, 7)
		}
	case hasDay:
		at = at.AddDate(0, 0, day)
	}
	if !at.After(now) {
		at = at.AddDate(0, 0, 1)
	}
	for _, w := range []string{"tomorrow", "today", "tonight", "this morning", "in the morning", "in the evening", "morning", "evening", "noon",
		"מחר", "היום", "הערב", "בבוקר", "בערב", "בצהריים"} {
		rest = strings.ReplaceAll(rest, w, " ")
	}
	text = strings.Trim(reSpaces.ReplaceAllString(rest, " "), " ,.")
	text = strings.TrimPrefix(strings.TrimPrefix(text, "to "), "that ")
	text = strings.TrimSuffix(strings.TrimSuffix(text, " at"), " ב")
	args["time"] = at.Format("2006-01-02T15:04:05")
	return finishReminder(args, text, repeat), true
}

// normalizeReminderPhrase turns "set a reminder for 3 pm to X" / "set a reminder in 5 minutes" (and the
// recogniser's "set a reminder to 5 minutes") into the "remind me ..." form the parser understands.
func normalizeReminderPhrase(t string) string {
	m := reSetReminder.FindStringSubmatch(t)
	if m == nil {
		return t
	}
	rest := strings.TrimSpace(m[1])
	rest = strings.TrimPrefix(rest, "for ")
	if d := reToDuration.FindStringSubmatch(rest); d != nil {
		rest = "in " + d[1]
	}
	if rest != "" && rest[0] >= '0' && rest[0] <= '9' {
		rest = "at " + rest
	}
	return "remind me " + rest
}

func finishReminder(args map[string]interface{}, text, repeat string) offlinePlan {
	if text == "" {
		text = "Reminder"
	}
	args["text"] = text
	if repeat != "none" {
		args["repeat"] = repeat
	}
	return offlinePlan{Kind: "android", Args: args, What: "set_reminder", Name: text}
}
