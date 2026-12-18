package agent

import (
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/dailyreview"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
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

func TestPlanWeekdayEvents(t *testing.T) {
	thu := time.Date(2026, 12, 17, 16, 0, 0, 0, time.Local) // Thursday
	mk := func(start, end string, allDay bool) map[string]interface{} {
		return map[string]interface{}{"action": "create_event", "title": "Vacation", "all_day": allDay, "start_time": start, "end_time": end}
	}
	span := func(p []map[string]interface{}) []string {
		var o []string
		for _, e := range p {
			o = append(o, e["start_time"].(string)[:10]+">"+e["end_time"].(string)[:10])
		}
		return o
	}
	check := func(name string, got []map[string]interface{}, want ...string) {
		t.Helper()
		g := span(got)
		if len(g) != len(want) {
			t.Errorf("%s: got %v want %v", name, g, want)
			return
		}
		for i := range g {
			if g[i] != want[i] {
				t.Errorf("%s: got %v want %v", name, g, want)
			}
		}
	}
	// The bad rating: the model picked Monday. "and" means separate events, one per day.
	check("list", planWeekdayEvents("add two full days vacation next week on Wednesday and Thursday", mk("2026-12-21T00:00:00", "2026-12-22T00:00:00", true), thu),
		"2026-12-23>2026-12-24", "2026-12-24>2026-12-25")
	// Even when the model's own date was right, a list still becomes separate events.
	check("list right", planWeekdayEvents("vacation next week Wednesday and Thursday", mk("2026-12-23T00:00:00", "2026-12-25T00:00:00", true), thu),
		"2026-12-23>2026-12-24", "2026-12-24>2026-12-25")
	// Monday and Wednesday: two events, not a block.
	check("gap", planWeekdayEvents("day off next Monday and Wednesday", mk("2026-12-22T00:00:00", "2026-12-23T00:00:00", true), thu),
		"2026-12-21>2026-12-22", "2026-12-23>2026-12-24")
	// "from ... to ...": one event.
	check("range", planWeekdayEvents("vacation from Wednesday to Friday next week", mk("2026-12-21T00:00:00", "2026-12-22T00:00:00", true), thu),
		"2026-12-23>2026-12-26")
	check("range dash", planWeekdayEvents("conference next week Mon-Wed", mk("2026-12-24T00:00:00", "2026-12-25T00:00:00", true), thu),
		"2026-12-21>2026-12-24")
	check("range hebrew", planWeekdayEvents("תוסיף חופשה מיום רביעי עד יום חמישי בשבוע הבא", mk("2026-12-21T00:00:00", "2026-12-22T00:00:00", true), thu),
		"2026-12-23>2026-12-25")
	// One weekday, wrong day: moved. Right day: untouched. No weekday: untouched.
	check("single", planWeekdayEvents("holiday next Wednesday", mk("2026-12-21T00:00:00", "2026-12-22T00:00:00", true), thu), "2026-12-23>2026-12-24")
	if planWeekdayEvents("holiday next Wednesday", mk("2026-12-23T00:00:00", "2026-12-24T00:00:00", true), thu) != nil {
		t.Error("right day must not change")
	}
	if planWeekdayEvents("add vacation on the 21st", mk("2026-12-21T00:00:00", "2026-12-22T00:00:00", true), thu) != nil {
		t.Error("no weekday named")
	}
	// Timed single event keeps time and length; timed list is left to the model.
	timed := mk("2026-12-21T14:00:00", "2026-12-21T15:30:00", false)
	p := planWeekdayEvents("dentist next Wednesday at 2", timed, thu)
	if len(p) != 1 || p[0]["start_time"] != "2026-12-23T14:00:00" || p[0]["end_time"] != "2026-12-23T15:30:00" {
		t.Errorf("timed: %v", p)
	}
	if planWeekdayEvents("gym Monday and Wednesday at 6", mk("2026-12-22T18:00:00", "2026-12-22T19:00:00", false), thu) != nil {
		t.Error("timed list is for the model")
	}
	// Hebrew list with attached prefixes.
	check("hebrew list", planWeekdayEvents("תוסיף חופשה בשבוע הבא ביום רביעי וחמישי", mk("2026-12-21T00:00:00", "2026-12-22T00:00:00", true), thu),
		"2026-12-23>2026-12-24", "2026-12-24>2026-12-25")
	if got := eventKey(mk("2026-12-23T00:00:00", "", true)); got != "vacation|20261223" {
		t.Errorf("eventKey %q", got)
	}
}

func TestFixQueryRange(t *testing.T) {
	thu := time.Date(2026, 12, 17, 17, 30, 0, 0, time.Local) // Thursday
	q := func(a, b string) map[string]interface{} {
		return map[string]interface{}{"action": "query_events", "start_time": a, "end_time": b}
	}
	// The bad rating: "next week" was asked as 18th to 25th, which pulled in today's events.
	a := q("2026-12-18T00:00:00", "2026-12-25T00:00:00")
	if !fixQueryRange("show me what I have next week", a, thu) || a["start_time"] != "2026-12-20T00:00:00" || a["end_time"] != "2026-12-27T00:00:00" {
		t.Errorf("next week: %v", a)
	}
	// Already the right week: untouched.
	if fixQueryRange("what do I have next week", q("2026-12-20T00:00:00", "2026-12-27T00:00:00"), thu) {
		t.Error("correct range must not change")
	}
	// Weekdays named: exactly those days.
	w := q("2026-12-21T00:00:00", "2026-12-28T00:00:00")
	if !fixQueryRange("what do I have on Wednesday and Thursday next week", w, thu) || w["start_time"] != "2026-12-23T00:00:00" || w["end_time"] != "2026-12-25T00:00:00" {
		t.Errorf("weekdays: %v", w)
	}
	// Hebrew; and no phrase means no change; sundays: next week from a Sunday starts a week later.
	h := q("2026-12-18T00:00:00", "2026-12-25T00:00:00")
	if !fixQueryRange("מה יש לי בשבוע הבא", h, thu) || h["start_time"] != "2026-12-20T00:00:00" {
		t.Errorf("hebrew: %v", h)
	}
	if fixQueryRange("what do I have tomorrow", q("2026-12-18T00:00:00", "2026-12-19T00:00:00"), thu) {
		t.Error("no week phrase")
	}
	sun := time.Date(2026, 12, 20, 9, 0, 0, 0, time.Local)
	s := q("2026-12-21T00:00:00", "2026-12-28T00:00:00")
	if !fixQueryRange("show next week", s, sun) || s["start_time"] != "2026-12-27T00:00:00" {
		t.Errorf("from a sunday: %v", s)
	}
	if fixQueryRange("add vacation next week", map[string]interface{}{"action": "create_event"}, thu) {
		t.Error("only lookups")
	}
}

func TestFixQueryRangeDayOfMonth(t *testing.T) {
	thu := time.Date(2026, 12, 17, 17, 30, 0, 0, time.Local)
	// The bad rating: "the 31 of this month" listed today's events.
	a := map[string]interface{}{"action": "query_events", "start_time": "2026-12-17T00:00:00", "end_time": "2026-12-18T00:00:00"}
	if !fixQueryRange("show me what I have on the 31 of this month", a, thu) || a["start_time"] != "2026-12-31T00:00:00" || a["end_time"] != "2027-01-01T00:00:00" {
		t.Errorf("31 of this month: %v", a)
	}
	b := map[string]interface{}{"action": "query_events", "start_time": "2026-12-17T00:00:00", "end_time": "2026-12-18T00:00:00"}
	if !fixQueryRange("what's on the 5th", b, thu) || b["start_time"] != "2027-01-05T00:00:00" {
		t.Errorf("past 5th means next month: %v", b)
	}
	if _, ok := dayOfMonthIn("the 31st of next month", thu); !ok {
		t.Error("january has 31 days")
	}
	if _, ok := dayOfMonthIn("the 31st of next month", time.Date(2026, 3, 3, 0, 0, 0, 0, time.Local)); ok {
		t.Error("april has no 31st")
	}
}

func TestDailyReviewIsNeverFastLane(t *testing.T) {
	if !isDailyReview(processOptions{SessionKey: "websocket:ws:abc#daily-review", UserMessage: "Daily review. Do these"}) ||
		!isDailyReview(processOptions{SessionKey: "heartbeat", ChatID: "ws:abc#daily-review", UserMessage: "Daily review. x"}) ||
		isDailyReview(processOptions{SessionKey: "heartbeat", ChatID: "ws:abc", UserMessage: "Daily review. x"}) ||
		isDailyReview(processOptions{SessionKey: "websocket:ws:abc#daily-review", UserMessage: "what is the capital of France"}) {
		t.Fatal("daily review session detection")
	}
}

func TestKeepToolsAndGate(t *testing.T) {
	defs := []providers.ToolDefinition{{Function: providers.ToolFunctionDefinition{Name: "android"}}, {Function: providers.ToolFunctionDefinition{Name: "web_search"}}, {Function: providers.ToolFunctionDefinition{Name: "weather"}}}
	got := keepTools(defs, "android", "weather", "memory")
	if len(got) != 2 || got[0].Function.Name != "android" || got[1].Function.Name != "weather" {
		t.Fatalf("%v", got)
	}
	var g dailyreview.Gate
	now := time.Now()
	if !g.Try(now) || g.Try(now.Add(10*time.Second)) || !g.Try(now.Add(2*time.Minute)) {
		t.Fatal("gate must allow one review per window")
	}
}
