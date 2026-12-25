package agent

import (
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/dailyreview"
)

func TestBriefCalendarNeedsNoModel(t *testing.T) {
	data := "Events found: 2\n---\nTitle: Trip\nStart: 2026-12-26T00:00:00\nAll day: true\n---\nTitle: Dentist\nStart: 2026-12-26T09:00:00\n"
	got, ok := plainSection("English")(dailyreview.SectionCalendar, data)
	if !ok || got != "- 09:00 Dentist\n- All day: Trip" {
		t.Fatalf("%v %q", ok, got)
	}
}
