package agent

import (
	"regexp"
	"sort"
	"strings"
	"time"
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
	reWordToken = regexp.MustCompile(`[\p{L}]+`)
	reNextWeek  = regexp.MustCompile(`(?i)\bnext week\b|שבוע הבא|בשבוע הבא|שבוע הקרוב`)
	reThisWeek  = regexp.MustCompile(`(?i)\bthis week\b|השבוע|שבוע זה`)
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

// fixEventWeekdays corrects a create_event call whose dates contradict the weekdays in the user's message.
// It returns true when it changed the arguments.
func fixEventWeekdays(userText string, args map[string]interface{}, now time.Time) bool {
	if a, _ := args["action"].(string); a != "create_event" {
		return false
	}
	days := weekdaysIn(userText)
	if len(days) == 0 {
		return false
	}
	start, ok := parseEventArg(args["start_time"])
	if !ok {
		return false
	}
	for _, d := range days {
		if start.Weekday() == d { // the model's date is on a weekday the user named: leave it alone
			return false
		}
	}
	dates := datesFor(userText, days, now)
	first, last := dates[0], dates[len(dates)-1]
	if int(last.Sub(first).Hours()/24)+1 != len(dates) {
		return false // Monday and Wednesday, say: two separate days, not one block. Not guessing.
	}
	allDay, _ := args["all_day"].(bool)
	const f = "2006-01-02T15:04:05"
	if allDay {
		args["start_time"] = first.Format(f)
		args["end_time"] = last.AddDate(0, 0, 1).Format(f) // the midnight after the last day
		return true
	}
	if len(dates) != 1 {
		return false
	}
	// A timed event keeps its time of day and length; only the date was wrong.
	dur := time.Hour
	if end, ok := parseEventArg(args["end_time"]); ok && end.After(start) {
		dur = end.Sub(start)
	}
	ns := time.Date(first.Year(), first.Month(), first.Day(), start.Hour(), start.Minute(), 0, 0, now.Location())
	args["start_time"] = ns.Format(f)
	args["end_time"] = ns.Add(dur).Format(f)
	return true
}
