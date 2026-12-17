package agent

import (
	"strings"
	"testing"
	"time"
)

func TestFastReplyFor(t *testing.T) {
	ok := map[string]interface{}{"action": "set_alarm"}
	if r, good := fastReplyFor("android", ok, "Alarm set for 07:00", false); !good || r != "Alarm set for 07:00" {
		t.Fatalf("%q %v", r, good)
	}
	cases := []struct {
		tool, action, result string
		isErr                bool
	}{
		{"android", "set_alarm", "Alarm set for 07:00", true},
		{"android", "search_contacts", "Contacts found: 1", false},
		{"android", "call", "Permission not granted for calling", false},
		{"android", "media_play_pause", "Sent the play command. Tell the user to press play; do not call this again.", false},
		{"android", "set_alarm", "line one\nline two", false},
		{"web_search", "", "ok", false},
		{"android", "set_alarm", "", false},
	}
	for i, c := range cases {
		args := map[string]interface{}{"action": c.action}
		if _, good := fastReplyFor(c.tool, args, c.result, c.isErr); good {
			t.Fatalf("case %d should go back to the model", i)
		}
	}
}

func TestFastCalendarReply(t *testing.T) {
	ev := []cardEvent{{Title: "A", Start: "2026-12-17T10:00:00"}, {Title: "B", Start: "2026-12-17T11:00:00"}}
	if txt, ok := fastCalendarReply("en", "websocket", "text", ev, true); !ok || txt != "You have 2 events:" {
		t.Fatalf("got %q %v", txt, ok)
	}
	if txt, ok := fastCalendarReply("en", "websocket", "text", ev[:1], true); !ok || txt != "You have 1 event:" {
		t.Fatalf("got %q %v", txt, ok)
	}
	if _, ok := fastCalendarReply("en", "telegram", "text", ev, true); ok {
		t.Fatal("other channels must go through the model")
	}
	if _, ok := fastCalendarReply("en", "websocket", "text", nil, true); ok {
		t.Fatal("empty result must go back to the model")
	}
	if _, ok := fastCalendarReply("en", "websocket", "text", ev, false); ok {
		t.Fatal("not a calendar query")
	}
}

func TestSpokenCalendarForTheOverlay(t *testing.T) {
	ev := parseEventsResult("Events found: 2\n---\nID: 1\nTitle: Vacation\nStart: 2026-12-17T00:00:00\nEnd: 2026-12-18T00:00:00\nAll day: true\n---\nID: 2\nTitle: Movie Screening\nStart: 2026-12-17T17:30:00\nEnd: 2026-12-17T20:30:00\nLocation: Planet Rishon\n")
	want := "You have 2 events. Vacation, all day. Movie Screening, at 5:30 PM, 3 hours, at Planet Rishon."
	for _, mode := range []string{"assistant", "voice"} {
		got, ok := fastCalendarReply("en", "websocket", mode, ev, true)
		if !ok || got != want {
			t.Fatalf("%s: got %q ok=%v", mode, got, ok)
		}
	}
	// The chat keeps the short lead-in because the day view is drawn next to it.
	if got, _ := fastCalendarReply("en", "websocket", "text", ev, true); got != "You have 2 events:" {
		t.Fatalf("text mode: %q", got)
	}
}

func TestFastReplyForSendEmail(t *testing.T) {
	got, ok := fastReplyFor("send_email", map[string]interface{}{"to": "a@b.com"}, "Email sent to a@b.com.", false)
	if !ok || got != "Email sent to a@b.com." {
		t.Fatalf("got %q %v", got, ok)
	}
	if _, ok := fastReplyFor("send_email", nil, "Email sent to a@b.com.", true); ok {
		t.Fatal("an error result must go back to the model")
	}
	if _, ok := fastReplyFor("send_email", nil, "SMTP is not configured", false); ok {
		t.Fatal("only a sent email is a finished answer")
	}
}

func TestFastReplyForCreateEvent(t *testing.T) {
	args := map[string]interface{}{
		"action": "create_event", "title": "Vacation", "all_day": true,
		"start_time": "2026-12-23T00:00:00", "end_time": "2026-12-25T00:00:00",
	}
	got, ok := fastReplyFor("android", args, "Event created: Vacation (ID: 12)", false)
	if !ok || got != "Added Vacation, Wed 23 Dec – Thu 24 Dec (all day)." {
		t.Errorf("all-day range: %q ok=%v", got, ok)
	}
	args["end_time"] = "2026-12-24T00:00:00"
	got, _ = fastReplyFor("android", args, "Event created: Vacation (ID: 12)", false)
	if got != "Added Vacation on Wed 23 Dec (all day)." {
		t.Errorf("single day: %q", got)
	}
	timed := map[string]interface{}{"action": "create_event", "title": "Dentist", "start_time": "2026-12-23T14:00:00", "end_time": "2026-12-23T15:00:00"}
	got, _ = fastReplyFor("android", timed, "Event created: Dentist (ID: 3)", false)
	if got != "Added Dentist on Wed 23 Dec, 14:00–15:00." {
		t.Errorf("timed: %q", got)
	}
	if _, ok := fastReplyFor("android", args, "Failed to create event: x", true); ok {
		t.Error("errors must go back to the model")
	}
}

func TestUpcomingDays(t *testing.T) {
	now := time.Date(2026, 12, 17, 16, 0, 0, 0, time.Local)
	got := upcomingDays(now)
	for _, want := range []string{"Thu 2026-12-17 (today)", "Fri 2026-12-18 (tomorrow)", "Wed 2026-12-23", "Thu 2026-12-24", "Wed 2026-12-30"} {
		if !strings.Contains(got, want) {
			t.Errorf("missing %q in %s", want, got)
		}
	}
}

func TestFixEventWeekdays(t *testing.T) {
	thu := time.Date(2026, 12, 17, 16, 0, 0, 0, time.Local) // Thursday
	// The case from the bad rating: the model picked Monday 21st for "Wednesday and Thursday next week".
	args := map[string]interface{}{"action": "create_event", "title": "Vacation", "all_day": true,
		"start_time": "2026-12-21T00:00:00", "end_time": "2026-12-22T00:00:00"}
	if !fixEventWeekdays("add two full days vacation next week on Wednesday and Thursday", args, thu) {
		t.Fatal("expected a correction")
	}
	if args["start_time"] != "2026-12-23T00:00:00" || args["end_time"] != "2026-12-25T00:00:00" {
		t.Errorf("got %v - %v", args["start_time"], args["end_time"])
	}
	// Already right: untouched.
	ok := map[string]interface{}{"action": "create_event", "all_day": true, "start_time": "2026-12-23T00:00:00", "end_time": "2026-12-25T00:00:00"}
	if fixEventWeekdays("vacation next week Wednesday and Thursday", ok, thu) {
		t.Error("correct dates must not change")
	}
	// No weekday in the sentence: untouched.
	if fixEventWeekdays("add vacation on the 21st", map[string]interface{}{"action": "create_event", "start_time": "2026-12-21T00:00:00"}, thu) {
		t.Error("no weekday named, nothing to check")
	}
	// A timed event keeps its time and length.
	timed := map[string]interface{}{"action": "create_event", "title": "Dentist", "start_time": "2026-12-21T14:00:00", "end_time": "2026-12-21T15:30:00"}
	if !fixEventWeekdays("dentist next Wednesday at 2", timed, thu) {
		t.Fatal("expected a correction")
	}
	if timed["start_time"] != "2026-12-23T14:00:00" || timed["end_time"] != "2026-12-23T15:30:00" {
		t.Errorf("timed: %v - %v", timed["start_time"], timed["end_time"])
	}
	// Hebrew.
	he := map[string]interface{}{"action": "create_event", "all_day": true, "start_time": "2026-12-21T00:00:00", "end_time": "2026-12-22T00:00:00"}
	if !fixEventWeekdays("תוסיף חופשה בשבוע הבא ביום רביעי וחמישי", he, thu) || he["start_time"] != "2026-12-23T00:00:00" || he["end_time"] != "2026-12-25T00:00:00" {
		t.Errorf("hebrew: %v", he)
	}
	// Separate days are not guessed.
	gap := map[string]interface{}{"action": "create_event", "all_day": true, "start_time": "2026-12-22T00:00:00"}
	if fixEventWeekdays("off next week on Monday and Wednesday", gap, thu) {
		t.Error("non-contiguous days must not be merged")
	}
}
