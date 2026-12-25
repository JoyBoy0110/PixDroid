package agent

import (
	"fmt"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// A model that is rate limited falls back to a small one, and small models get "next week Wednesday and
// Thursday" wrong (they pick the Monday). The user's own words are the ground truth: when they name weekdays and
// the dates the model chose fall on other weekdays, the dates are recomputed here, in code.

var weekdayWords = map[string]time.Weekday{
	"sunday": time.Sunday, "monday": time.Monday, "tuesday": time.Tuesday, "wednesday": time.Wednesday,
	"thursday": time.Thursday, "friday": time.Friday, "saturday": time.Saturday,
	"sun": time.Sunday, "mon": time.Monday, "tue": time.Tuesday, "tues": time.Tuesday, "wed": time.Wednesday,
	"thu": time.Thursday, "thur": time.Thursday, "thurs": time.Thursday, "fri": time.Friday, "sat": time.Saturday,
	"ראשון": time.Sunday, "שני": time.Monday, "שלישי": time.Tuesday, "רביעי": time.Wednesday,
	"חמישי": time.Thursday, "שישי": time.Friday, "שבת": time.Saturday,
}

var (
	reWordToken  = regexp.MustCompile(`[\p{L}]+`)
	reDayOfMonth = regexp.MustCompile(`(?i)\b(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+of\s+(this|the|next)\s+month\b|\bon\s+the\s+(\d{1,2})(?:st|nd|rd|th)\b`)
	reNextWeek   = regexp.MustCompile(`(?i)\bnext week\b|שבוע הבא|בשבוע הבא|שבוע הקרוב`)
	reThisWeek   = regexp.MustCompile(`(?i)\bthis week\b|השבוע|שבוע זה`)
)

// weekdaysIn returns the weekdays the user named, in the order of the week (Sunday first).
func weekdaysIn(text string) []time.Weekday {
	seen := map[time.Weekday]bool{}
	for _, w := range reWordToken.FindAllString(strings.ToLower(text), -1) {
		// Hebrew attaches "in" and "and" to the word: בשלישי, וחמישי, ובשבת.
		for _, cand := range []string{w, strings.TrimPrefix(w, "ב"), strings.TrimPrefix(w, "ו"), strings.TrimPrefix(strings.TrimPrefix(w, "ו"), "ב")} {
			if d, ok := weekdayWords[cand]; ok {
				seen[d] = true
				break
			}
		}
	}
	var out []time.Weekday
	for d := time.Sunday; d <= time.Saturday; d++ {
		if seen[d] {
			out = append(out, d)
		}
	}
	return out
}

// datesFor resolves the named weekdays to dates. Weeks start on Sunday (Israel). "next week" is the week after
// this one, "this week" the current one; with neither, the next occurrence of each weekday after today.
func datesFor(text string, days []time.Weekday, now time.Time) []time.Time {
	today := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, now.Location())
	weekStart := today.AddDate(0, 0, -int(today.Weekday()))
	var out []time.Time
	for _, d := range days {
		var dt time.Time
		switch {
		case reNextWeek.MatchString(text):
			dt = weekStart.AddDate(0, 0, 7+int(d))
		case reThisWeek.MatchString(text):
			dt = weekStart.AddDate(0, 0, int(d))
		default:
			diff := (int(d) - int(today.Weekday()) + 7) % 7
			if diff == 0 {
				diff = 7
			}
			dt = today.AddDate(0, 0, diff)
		}
		out = append(out, dt)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Before(out[j]) })
	return out
}

func sameDay(a, b time.Time) bool { return a.Format("20060102") == b.Format("20060102") }

// Words that join two weekdays into one stretch of time ("from Wednesday to Friday").
var rangeConnectors = map[string]bool{
	"to": true, "until": true, "till": true, "through": true, "thru": true, "between": true, "עד": true, "ועד": true,
}

// weekdaysAsRange reports whether the user described a stretch ("from Wednesday to Friday", "Wed-Fri",
// "between Monday and Wednesday") rather than a list ("Monday and Wednesday", "Wednesday, Thursday").
// A stretch is one event; a list is one event per day.
func weekdaysAsRange(text string) bool {
	t := strings.NewReplacer("-", " to ", "–", " to ", "—", " to ").Replace(strings.ToLower(text))
	words := reWordToken.FindAllString(t, -1)
	prev := -1
	for i, w := range words {
		if !isWeekday(w) {
			continue
		}
		if prev >= 0 {
			for _, between := range words[prev+1 : i] {
				if rangeConnectors[between] {
					return true
				}
			}
		}
		if i > 0 && words[i-1] == "between" {
			return true
		}
		prev = i
	}
	return false
}

func isWeekday(word string) bool {
	for _, cand := range []string{word, strings.TrimPrefix(word, "ב"), strings.TrimPrefix(word, "ו"), strings.TrimPrefix(strings.TrimPrefix(word, "ו"), "ב")} {
		if _, ok := weekdayWords[cand]; ok {
			return true
		}
	}
	return false
}

// Words that, directly before a weekday, ask for a weekly repeat. Japanese is not covered: the weekday
// table has no Japanese words.
var everyWords = map[string]bool{"every": true, "each": true, "כל": true, "בכל": true, "וכל": true, "ובכל": true}

// asksWeeklyRepeat reports "every Monday", "each Friday", "כל יום שני".
func asksWeeklyRepeat(text string) bool {
	if weekdaysAsRange(text) {
		return false
	}
	words := reWordToken.FindAllString(strings.ToLower(text), -1)
	for i := 0; i+1 < len(words); i++ {
		if !everyWords[words[i]] {
			continue
		}
		j := i + 1
		if words[j] == "יום" && j+1 < len(words) {
			j++
		}
		// "כל שני ימים" is "every two days", not Monday.
		if isWeekday(words[j]) && !(j+1 < len(words) && (words[j+1] == "ימים" || words[j+1] == "שבועות")) {
			return true
		}
	}
	return false
}

// offDayRefusals checks the events of a weekly repeat before any of them is made: it returns, for each
// model call (index from origin) that puts an event on a weekday the user did not name, what to tell the model.
// Only a title listed more than once is a repeat: "every Monday gym, and lunch tomorrow" keeps its lunch.
func offDayRefusals(userText string, calls []providers.ToolCall, origin []int) map[int]string {
	if !asksWeeklyRepeat(userText) {
		return nil
	}
	named := weekdaysIn(userText)
	wanted := map[time.Weekday]bool{}
	var names []string
	for _, d := range named {
		wanted[d] = true
		names = append(names, d.String())
	}
	isCreate := func(tc providers.ToolCall) bool {
		return tc.Name == "android" && tc.Arguments["action"] == "create_event" && tc.Arguments["repeat_days"] == nil
	}
	listed := map[string]int{}
	for _, tc := range calls {
		if isCreate(tc) {
			listed[fmt.Sprint(tc.Arguments["title"])]++
		}
	}
	wrong := map[int][]string{}
	for i, tc := range calls {
		if !isCreate(tc) || listed[fmt.Sprint(tc.Arguments["title"])] < 2 {
			continue
		}
		if start, ok := parseEventArg(tc.Arguments["start_time"]); ok && !wanted[start.Weekday()] {
			wrong[origin[i]] = append(wrong[origin[i]], start.Format("2006-01-02")+" is a "+start.Weekday().String())
		}
	}
	out := map[int]string{}
	for i, dates := range wrong {
		out[i] = "Not added: " + strings.Join(dates, ", ") + ", but the user asked for " + strings.Join(names, " and ") +
			". Nothing from this call was added. Send one create_event with repeat_days and repeat_until instead of listing dates."
	}
	return out
}

// planWeekdayEvents returns the create_event calls that match the weekdays in the user's message, or nil when
// the model's call is fine or there is nothing safe to say. A weekly repeat is never re-planned: see offDayRefusals.
//   - one weekday, model picked another: that day
//   - several weekdays as a list, all-day: one event per day
//   - several weekdays as a stretch ("from Wednesday to Friday"): one event over the stretch
func planWeekdayEvents(userText string, args map[string]interface{}, now time.Time) []map[string]interface{} {
	if a, _ := args["action"].(string); a != "create_event" {
		return nil
	}
	days := weekdaysIn(userText)
	if len(days) == 0 || asksWeeklyRepeat(userText) {
		return nil
	}
	start, ok := parseEventArg(args["start_time"])
	if !ok {
		return nil
	}
	dates := datesFor(userText, days, now)
	allDay, _ := args["all_day"].(bool)
	const f = "2006-01-02T15:04:05"
	clone := func() map[string]interface{} {
		c := make(map[string]interface{}, len(args))
		for k, v := range args {
			c[k] = v
		}
		return c
	}
	onNamedDay := false
	for _, d := range days {
		if start.Weekday() == d {
			onNamedDay = true
		}
	}

	switch {
	case len(dates) >= 2 && weekdaysAsRange(userText):
		if !allDay || onNamedDay {
			return nil // timed stretches and calls that already start on a named day are left to the model
		}
		c := clone()
		c["start_time"] = dates[0].Format(f)
		c["end_time"] = dates[len(dates)-1].AddDate(0, 0, 1).Format(f)
		return []map[string]interface{}{c}
	case len(dates) >= 2:
		if !allDay {
			return nil // different times for different days: the model has to read those
		}
		var out []map[string]interface{}
		for _, d := range dates {
			c := clone()
			c["start_time"] = d.Format(f)
			c["end_time"] = d.AddDate(0, 0, 1).Format(f)
			out = append(out, c)
		}
		return out
	default:
		if onNamedDay {
			return nil
		}
		c := clone()
		d := dates[0]
		if allDay {
			c["start_time"] = d.Format(f)
			c["end_time"] = d.AddDate(0, 0, 1).Format(f)
			return []map[string]interface{}{c}
		}
		// A timed event keeps its time of day and length; only the date was wrong.
		dur := time.Hour
		if end, ok := parseEventArg(args["end_time"]); ok && end.After(start) {
			dur = end.Sub(start)
		}
		ns := time.Date(d.Year(), d.Month(), d.Day(), start.Hour(), start.Minute(), 0, 0, now.Location())
		c["start_time"] = ns.Format(f)
		c["end_time"] = ns.Add(dur).Format(f)
		return []map[string]interface{}{c}
	}
}

// eventKey identifies a created event within one turn so a repeated call is not run twice.
func eventKey(args map[string]interface{}) string {
	title, _ := args["title"].(string)
	if st, ok := parseEventArg(args["start_time"]); ok {
		return strings.ToLower(strings.TrimSpace(title)) + "|" + st.Format("20060102")
	}
	return ""
}

// fixQueryRange makes a calendar lookup cover what the user asked for. Small models answer "next week" with
// "the next 7 days from tomorrow", which shows today's events as next week's. Weeks start on Sunday.
//   - weekdays named ("Wednesday and Thursday next week"): exactly those days
//   - "next week": the whole week after this one, Sunday to Saturday
//
// It changes the arguments in place and reports whether it did.
func fixQueryRange(userText string, args map[string]interface{}, now time.Time) bool {
	if a, _ := args["action"].(string); a != "query_events" {
		return false
	}
	const f = "2006-01-02T15:04:05"
	var from, to time.Time
	if days := weekdaysIn(userText); len(days) > 0 {
		dates := datesFor(userText, days, now)
		from, to = dates[0], dates[len(dates)-1].AddDate(0, 0, 1)
	} else if d, ok := dayOfMonthIn(userText, now); ok {
		from, to = d, d.AddDate(0, 0, 1)
	} else if reNextWeek.MatchString(userText) {
		today := time.Date(now.Year(), now.Month(), now.Day(), 0, 0, 0, 0, now.Location())
		from = today.AddDate(0, 0, 7-int(today.Weekday()))
		to = from.AddDate(0, 0, 7)
	} else {
		return false
	}
	curFrom, ok1 := parseEventArg(args["start_time"])
	curTo, ok2 := parseEventArg(args["end_time"])
	if ok1 && ok2 && sameDay(curFrom, from) && sameDay(curTo, to) {
		return false
	}
	args["start_time"], args["end_time"] = from.Format(f), to.Format(f)
	return true
}

// dayOfMonthIn reads "the 31st of this month", "31 of next month", "on the 5th": the date, or false when
// the month has no such day. A bare "on the 5th" means this month, or next if it already passed.
func dayOfMonthIn(text string, now time.Time) (time.Time, bool) {
	m := reDayOfMonth.FindStringSubmatch(text)
	if m == nil {
		return time.Time{}, false
	}
	n := m[1]
	if n == "" {
		n = m[3]
	}
	day, err := strconv.Atoi(n)
	if err != nil || day < 1 || day > 31 {
		return time.Time{}, false
	}
	month := time.Date(now.Year(), now.Month(), 1, 0, 0, 0, 0, now.Location())
	switch strings.ToLower(m[2]) {
	case "next":
		month = month.AddDate(0, 1, 0)
	case "":
		if day < now.Day() {
			month = month.AddDate(0, 1, 0)
		}
	}
	d := time.Date(month.Year(), month.Month(), day, 0, 0, 0, 0, now.Location())
	if d.Month() != month.Month() {
		return time.Time{}, false
	}
	return d, true
}
