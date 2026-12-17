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
