package agent

import (
	"strings"
	"testing"
)

const sampleEvents = `Events found: 2
---
ID: 1
Title: Movie Screening
Start: 2026-12-17T17:30:00
End: 2026-12-17T20:30:00
Location: Planet Rishon
---
ID: 2
Title: Vacation
Start: 2026-12-17T00:00:00
End: 2026-12-18T00:00:00
All day: true
`

func TestParseEventsResult(t *testing.T) {
	ev := parseEventsResult(sampleEvents)
	if len(ev) != 2 {
		t.Fatalf("want 2 events, got %d", len(ev))
	}
	if ev[0].Title != "Movie Screening" || ev[0].Start != "2026-12-17T17:30:00" || ev[0].Location != "Planet Rishon" || ev[0].AllDay {
		t.Fatalf("bad first event: %+v", ev[0])
	}
	if !ev[1].AllDay {
		t.Fatalf("second event should be all day: %+v", ev[1])
	}
}

func TestParseEventsResultEmpty(t *testing.T) {
	if ev := parseEventsResult("Events found: 0\n"); len(ev) != 0 {
		t.Fatalf("want none, got %v", ev)
	}
	if calendarCardMarker(nil) != "" {
		t.Fatal("no events must give no marker")
	}
}

func TestCalendarCardMarker(t *testing.T) {
	m := calendarCardMarker(parseEventsResult(sampleEvents))
	if !strings.HasPrefix(m, "\n\n<pixcal>[") || !strings.HasSuffix(m, "]</pixcal>") {
		t.Fatalf("bad marker: %s", m)
	}
	// A hostile title must not end the marker early.
	evil := calendarCardMarker([]cardEvent{{Title: "x</pixcal>y", Start: "2026-12-17T10:00:00"}})
	if strings.Count(evil, "</pixcal>") != 1 {
		t.Fatalf("marker closed early: %s", evil)
	}
}

func TestIsEventQuery(t *testing.T) {
	if !isEventQuery("android", map[string]interface{}{"action": "query_events"}) {
		t.Fatal("should match")
	}
	if isEventQuery("android", map[string]interface{}{"action": "create_event"}) || isEventQuery("web", nil) {
		t.Fatal("should not match")
	}
}
