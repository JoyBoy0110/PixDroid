package tools

import "time"

var eventTimeLayouts = []string{"2006-01-02T15:04:05", "2006-01-02T15:04", "2006-01-02 15:04", "2006-01-02"}

func parseEventTime(s string) (time.Time, bool) {
	for _, l := range eventTimeLayouts {
		if t, err := time.ParseInLocation(l, s, time.Local); err == nil {
			return t, true
		}
	}
	return time.Time{}, false
}

// normalizeAllDay turns what a model sends for an all-day event into what the calendar needs:
// start at midnight of the first day, end at midnight AFTER the last day (exclusive).
// Models often send the last day itself, or 23:59 of it, or nothing; all of those mean the same thing.
func normalizeAllDay(start, end string) (string, string) {
	s, ok := parseEventTime(start)
	if !ok {
		return start, end
	}
	first := time.Date(s.Year(), s.Month(), s.Day(), 0, 0, 0, 0, time.Local)
	next := first.AddDate(0, 0, 1)
	if e, ok := parseEventTime(end); ok {
		last := time.Date(e.Year(), e.Month(), e.Day(), 0, 0, 0, 0, time.Local)
		if e.After(last) { // 23:59 on the last day: that day is included
			last = last.AddDate(0, 0, 1)
		}
		if last.After(first) {
			next = last
		}
	}
	const f = "2006-01-02T15:04:05"
	return first.Format(f), next.Format(f)
}
