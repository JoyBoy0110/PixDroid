package agent

import (
	"encoding/json"
	"strings"
)

// A reply that answers a calendar lookup carries the events as data after the text, so the app can
// draw a day view instead of only words:
//
//	<text>\n\n<pixcal>[{"t":"Title","s":"2026-12-17T17:30:00","e":"2026-12-17T20:30:00","ad":false,"l":"Place"}]</pixcal>
//
// The marker is added only to the message sent to the app, never saved in the session, so the model
// does not see it again. The app strips it before showing, copying or speaking the text.
const (
	calCardOpen  = "<pixcal>"
	calCardClose = "</pixcal>"
	maxCardItems = 40
)

type cardEvent struct {
	Title    string `json:"t"`
	Start    string `json:"s"`
	End      string `json:"e"`
	AllDay   bool   `json:"ad,omitempty"`
	Location string `json:"l,omitempty"`
}

// parseEventsResult reads the text the device returns for query_events:
//
//	Events found: 2
//	---
//	ID: 12
//	Title: Movie
//	Start: 2026-12-17T17:30:00
//	End: 2026-12-17T20:30:00
//	All day: true
//	Location: Cinema
func parseEventsResult(text string) []cardEvent {
	var out []cardEvent
	var cur *cardEvent
	flush := func() {
		if cur != nil && cur.Start != "" {
			out = append(out, *cur)
		}
		cur = nil
	}
	for _, line := range strings.Split(text, "\n") {
		line = strings.TrimRight(line, "\r")
		if strings.TrimSpace(line) == "---" {
			flush()
			cur = &cardEvent{}
			continue
		}
		if cur == nil {
			continue
		}
		key, val, ok := strings.Cut(line, ": ")
		if !ok {
			continue
		}
		switch key {
		case "Title":
			cur.Title = val
		case "Start":
			cur.Start = val
		case "End":
			cur.End = val
		case "All day":
			cur.AllDay = val == "true"
		case "Location":
			cur.Location = val
		}
	}
	flush()
	if len(out) > maxCardItems {
		out = out[:maxCardItems]
	}
	return out
}

// isEventQuery reports whether a tool call was the device calendar lookup.
func isEventQuery(toolName string, args map[string]interface{}) bool {
	if toolName != "android" {
		return false
	}
	a, _ := args["action"].(string)
	return a == "query_events"
}

// calendarCardMarker returns the marker for events, or "" when there is nothing to draw.
func calendarCardMarker(events []cardEvent) string {
	if len(events) == 0 {
		return ""
	}
	b, err := json.Marshal(events)
	if err != nil {
		return ""
	}
	// Never let the data close the marker early.
	s := strings.ReplaceAll(string(b), calCardClose, "")
	return "\n\n" + calCardOpen + s + calCardClose
}
