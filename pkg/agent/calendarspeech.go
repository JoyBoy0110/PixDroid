package agent

import (
	"fmt"
	"strings"
	"time"
)

const maxSpokenEvents = 6

// spokenEvents turns a calendar lookup into a sentence-per-event summary for voice and the overlay,
// which have no day view next to the reply: what, when and for how long.
func spokenEvents(locale string, events []cardEvent) string {
	ja := strings.HasPrefix(locale, "ja")
	var sb strings.Builder
	switch {
	case ja && len(events) == 1:
		sb.WriteString("予定が 1 件あります。")
	case ja:
		fmt.Fprintf(&sb, "予定が %d 件あります。", len(events))
	case len(events) == 1:
		sb.WriteString("You have 1 event. ")
	default:
		fmt.Fprintf(&sb, "You have %d events. ", len(events))
	}
	shown := events
	if len(shown) > maxSpokenEvents {
		shown = shown[:maxSpokenEvents]
	}
	for _, e := range shown {
		sb.WriteString(spokenEvent(ja, e))
		sb.WriteString(" ")
	}
	if more := len(events) - len(shown); more > 0 {
		if ja {
			fmt.Fprintf(&sb, "ほか %d 件。", more)
		} else {
			fmt.Fprintf(&sb, "And %d more.", more)
		}
	}
	return strings.TrimSpace(sb.String())
}

func spokenEvent(ja bool, e cardEvent) string {
	title := strings.TrimSpace(e.Title)
	if title == "" {
		if ja {
			title = "予定"
		} else {
			title = "Untitled event"
		}
	}
	start, okS := parseEventTime(e.Start)
	end, okE := parseEventTime(e.End)
	var when string
	switch {
	case e.AllDay:
		if ja {
			when = "終日"
		} else {
			when = "all day"
		}
	case okS:
		when = clock(ja, start)
		if okE && end.After(start) {
			when += ", " + durationWords(ja, end.Sub(start))
		}
	}
	out := title
	if when != "" {
		out += ", " + when
	}
	if loc := strings.TrimSpace(e.Location); loc != "" {
		if ja {
			out += ", 場所は " + loc
		} else {
			out += ", at " + loc
		}
	}
	return out + "."
}

func parseEventTime(s string) (time.Time, bool) {
	for _, layout := range []string{"2006-01-02T15:04:05", "2006-01-02T15:04", time.RFC3339} {
		if t, err := time.Parse(layout, s); err == nil {
			return t, true
		}
	}
	return time.Time{}, false
}

func clock(ja bool, t time.Time) string {
	if ja {
		return fmt.Sprintf("%d:%02d から", t.Hour(), t.Minute())
	}
	h := t.Hour() % 12
	if h == 0 {
		h = 12
	}
	ampm := "AM"
	if t.Hour() >= 12 {
		ampm = "PM"
	}
	if t.Minute() == 0 {
		return fmt.Sprintf("at %d %s", h, ampm)
	}
	return fmt.Sprintf("at %d:%02d %s", h, t.Minute(), ampm)
}

func durationWords(ja bool, d time.Duration) string {
	mins := int(d.Minutes())
	h, m := mins/60, mins%60
	if ja {
		switch {
		case h > 0 && m > 0:
			return fmt.Sprintf("%d 時間 %d 分", h, m)
		case h > 0:
			return fmt.Sprintf("%d 時間", h)
		}
		return fmt.Sprintf("%d 分", m)
	}
	plural := func(n int, w string) string {
		if n == 1 {
			return fmt.Sprintf("1 %s", w)
		}
		return fmt.Sprintf("%d %ss", n, w)
	}
	switch {
	case h > 0 && m > 0:
		return plural(h, "hour") + " " + plural(m, "minute")
	case h > 0:
		return plural(h, "hour")
	}
	return plural(m, "minute")
}
