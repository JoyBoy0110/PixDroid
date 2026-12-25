package tools

import "testing"

func TestNormalizeAllDay(t *testing.T) {
	cases := []struct{ start, end, wantStart, wantEnd string }{
		{"2026-12-23T00:00:00", "2026-12-25T00:00:00", "2026-12-23T00:00:00", "2026-12-25T00:00:00"},
		{"2026-12-23T09:00:00", "2026-12-24T23:59:00", "2026-12-23T00:00:00", "2026-12-25T00:00:00"},
		{"2026-12-23", "", "2026-12-23T00:00:00", "2026-12-24T00:00:00"},
		{"2026-12-23T00:00:00", "2026-12-23T00:00:00", "2026-12-23T00:00:00", "2026-12-24T00:00:00"},
		{"2026-12-23T00:00:00", "2026-12-22T00:00:00", "2026-12-23T00:00:00", "2026-12-24T00:00:00"},
	}
	for _, c := range cases {
		s, e := normalizeAllDay(c.start, c.end)
		if s != c.wantStart || e != c.wantEnd {
			t.Errorf("normalizeAllDay(%q,%q) = %q,%q want %q,%q", c.start, c.end, s, e, c.wantStart, c.wantEnd)
		}
	}
}

func TestMoveEventsAndCalendarParams(t *testing.T) {
	p, err := validateCalendarParams("move_events", map[string]interface{}{"event_ids": []interface{}{float64(702), "694"}, "calendar": "צבאי"})
	if err != nil || p["event_ids"] != "702,694" || p["calendar"] != "צבאי" {
		t.Fatalf("%v %v", p, err)
	}
	if _, err := validateCalendarParams("move_events", map[string]interface{}{"event_ids": "1"}); err == nil {
		t.Fatal("move without a calendar must fail")
	}
	p, _ = validateCalendarParams("create_event", map[string]interface{}{"title": "a", "start_time": "s", "calendar": "Work"})
	if p["calendar"] != "Work" {
		t.Fatalf("calendar dropped: %v", p)
	}
}
