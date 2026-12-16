package agent

import "testing"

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
	if txt, ok := fastCalendarReply("en", "websocket", ev, true); !ok || txt != "You have 2 events:" {
		t.Fatalf("got %q %v", txt, ok)
	}
	if txt, ok := fastCalendarReply("en", "websocket", ev[:1], true); !ok || txt != "You have 1 event:" {
		t.Fatalf("got %q %v", txt, ok)
	}
	if _, ok := fastCalendarReply("en", "telegram", ev, true); ok {
		t.Fatal("other channels must go through the model")
	}
	if _, ok := fastCalendarReply("en", "websocket", nil, true); ok {
		t.Fatal("empty result must go back to the model")
	}
	if _, ok := fastCalendarReply("en", "websocket", ev, false); ok {
		t.Fatal("not a calendar query")
	}
}
