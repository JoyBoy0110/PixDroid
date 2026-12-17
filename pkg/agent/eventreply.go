package agent

import (
	"fmt"
	"strings"
	"time"
)

var eventLayouts = []string{"2006-01-02T15:04:05", "2006-01-02T15:04", "2006-01-02 15:04", "2006-01-02"}

func parseEventArg(v interface{}) (time.Time, bool) {
	s, _ := v.(string)
	for _, l := range eventLayouts {
		if t, err := time.ParseInLocation(l, strings.TrimSpace(s), time.Local); err == nil {
			return t, true
		}
	}
	return time.Time{}, false
}

// eventAddedReply says exactly what was put in the calendar, with the weekday, so a wrong day is
// visible at once ("Wed 23 – Thu 24 Dec") instead of hiding behind "Got it".
func eventAddedReply(args map[string]interface{}) (string, bool) {
	title, _ := args["title"].(string)
	start, ok := parseEventArg(args["start_time"])
	if title == "" || !ok {
		return "", false
	}
	day := func(t time.Time) string { return t.Format("Mon 2 Jan") }
	allDay, _ := args["all_day"].(bool)
	end, hasEnd := parseEventArg(args["end_time"])
	if allDay {
		last := start
		if hasEnd && end.After(start) {
			last = end.AddDate(0, 0, -1) // the end of an all-day event is the midnight after its last day
			if last.Before(start) {
				last = start
			}
		}
		if last.Format("20060102") == start.Format("20060102") {
			return fmt.Sprintf("Added %s on %s (all day).", title, day(start)), true
		}
		return fmt.Sprintf("Added %s, %s – %s (all day).", title, day(start), day(last)), true
	}
	if hasEnd && end.Format("20060102") == start.Format("20060102") {
		return fmt.Sprintf("Added %s on %s, %s–%s.", title, day(start), start.Format("15:04"), end.Format("15:04")), true
	}
	return fmt.Sprintf("Added %s on %s at %s.", title, day(start), start.Format("15:04")), true
}

// upcomingDays lists the next two weeks with weekdays so the model never has to work out "next Wednesday".
func upcomingDays(now time.Time) string {
	var b strings.Builder
	for i := 0; i < 14; i++ {
		d := now.AddDate(0, 0, i)
		if i > 0 {
			b.WriteString(", ")
		}
		b.WriteString(d.Format("Mon 2006-01-02"))
		switch i {
		case 0:
			b.WriteString(" (today)")
		case 1:
			b.WriteString(" (tomorrow)")
		}
	}
	return b.String()
}
