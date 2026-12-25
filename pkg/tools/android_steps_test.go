package tools

import (
	"encoding/json"
	"fmt"
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

func stepsCall(raw string) providers.ToolCall {
	var args map[string]interface{}
	_ = json.Unmarshal([]byte(raw), &args)
	return providers.ToolCall{ID: "c", Name: "android", Arguments: args}
}

func TestExpandSteps(t *testing.T) {
	for name, raw := range map[string]string{
		"array":  `{"action":"steps","last":true,"steps":[{"action":"delete_event","event_id":5},{"action":"set_timer","steps":[{}]}]}`,
		"string": `{"action":"steps","last":"true","steps":"[{\"action\":\"delete_event\",\"event_id\":\"5\"},{\"action\":\"set_timer\"}]"}`,
	} {
		out, _, expanded, last := ExpandSteps([]providers.ToolCall{stepsCall(raw)})
		if !expanded || !last || len(out) != 2 || out[0].ID == out[1].ID || out[0].Arguments["event_id"] != "5" ||
			out[1].Arguments["steps"] != nil || !strings.Contains(out[0].Function.Arguments, "delete_event") {
			t.Errorf("%s: expanded=%v last=%v %+v", name, expanded, last, out)
		}
	}
	tooMany := `{"action":"steps","steps":[` + strings.Repeat(`{"action":"set_timer"},`, maxSteps) + `{"action":"set_timer"}]}`
	for _, raw := range []string{tooMany, `{"action":"steps"}`, `{"action":"steps","steps":"nope"}`,
		`{"action":"steps","steps":[{"title":"x"}]}`, `{"action":"steps","steps":[{"action":"steps"}]}`} {
		out, _, expanded, last := ExpandSteps([]providers.ToolCall{stepsCall(raw)})
		if expanded || last || len(out) != 1 || out[0].Arguments["action"] != "steps" {
			t.Errorf("%.60s must be left as it is", raw)
		}
	}
}

func TestDeviceFailed(t *testing.T) {
	for answer, want := range map[[2]string]bool{
		{"create_event", "Event created: Error review (ID: 3)"}:       false,
		{"create_event", "Calendar permission not granted."}:          true,
		{"delete_event", "Deleted 0 event(s)"}:                        true,
		{"delete_event", "Deleted 1 event(s)"}:                        false,
		{"move_events", "Moved 1 of 2 events to A.\nNot moved: 2: x"}: true,
		{"set_reminder", "Reminder set: call the failed supplier"}:    false,
		{"clipboard_copy", "Copied to clipboard: error"}:              false,
		{"set_volume", "Failed to set volume: x"}:                     true,
		{"delete_reminder", "No reminder matches \"x\"."}:             true,
	} {
		if got := deviceFailed(answer[0], answer[1]); got != want {
			t.Errorf("%v: got %v", answer, got)
		}
	}
}

func repeatDates(t *testing.T, args map[string]interface{}) []string {
	t.Helper()
	events, err := expandRepeat(args)
	if err != nil {
		t.Fatal(err)
	}
	var out []string
	for _, e := range events {
		out = append(out, e["start_time"].(string)+" "+fmt.Sprint(e["end_time"]))
	}
	return out
}

// The logged request: every Monday and Wednesday until 18.2.2027, 9:15 for 45 minutes.
func TestExpandRepeat(t *testing.T) {
	args := map[string]interface{}{"action": "create_event", "title": "not a daily",
		"start_time": "2026-12-28T09:15:00", "end_time": "2026-12-28T10:00:00",
		"repeat_days": "MO,WE", "repeat_until": "2027-02-18"}
	var want []string
	for _, d := range strings.Fields("2026-12-28 2026-12-30 2027-01-04 2027-01-06 2027-01-11 2027-01-13 2027-01-18 2027-01-20 " +
		"2027-01-25 2027-01-27 2027-02-01 2027-02-03 2027-02-08 2027-02-10 2027-02-15 2027-02-17") {
		want = append(want, d+"T09:15:00 "+d+"T10:00:00")
	}
	if got := repeatDates(t, args); !reflect.DeepEqual(got, want) {
		t.Fatalf("got %v", got)
	}
	// The end of the series in end_time, a start on a day that was not named, and other spellings.
	args["start_time"], args["end_time"] = "2026-12-27T09:15:00", "2027-02-18T10:00:00"
	args["repeat_days"], args["repeat_until"] = []interface{}{"monday", "Wed"}, "2027-02-18T23:59:00"
	if got := repeatDates(t, args); !reflect.DeepEqual(got, want) {
		t.Fatalf("got %v", got)
	}
	out, origin, expanded, _ := ExpandSteps([]providers.ToolCall{{ID: "c", Name: "android", Arguments: args}})
	if len(out) != 16 || origin[15] != 0 || expanded || out[0].Arguments["repeat_days"] != nil || out[0].ID == out[1].ID {
		t.Fatalf("expanded=%v %d calls", expanded, len(out))
	}
}

// The clock must not move when summer time starts.
func TestExpandRepeatAcrossDST(t *testing.T) {
	loc, err := time.LoadLocation("Asia/Jerusalem")
	if err != nil {
		t.Skip("no time zone data")
	}
	old := time.Local
	time.Local = loc
	defer func() { time.Local = old }()
	got := repeatDates(t, map[string]interface{}{"start_time": "2027-03-25T09:15:00", "end_time": "2027-03-25T10:00:00",
		"repeat_days": "TH", "repeat_until": "2027-04-01"})
	want := []string{"2027-03-25T09:15:00 2027-03-25T10:00:00", "2027-04-01T09:15:00 2027-04-01T10:00:00"}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("got %v", got)
	}
	got = repeatDates(t, map[string]interface{}{"start_time": "2027-03-25", "all_day": true, "repeat_days": "TH", "repeat_until": "2027-03-25"})
	if !reflect.DeepEqual(got, []string{"2027-03-25T00:00:00 2027-03-26T00:00:00"}) {
		t.Fatalf("all day: %v", got)
	}
}

func TestInvalidRepeatSaysWhy(t *testing.T) {
	for want, args := range map[string][2]string{
		"unknown day":              {"MO,XX", "2027-02-18"},
		"repeat_until is required": {"MO", ""},
		"repeat_days is required":  {"", "2027-02-18"},
		"before start_time":        {"MO", "2026-12-01"},
		"falls on repeat_days":     {"FR", "2026-12-29"},
		"more than 100":            {"MO,WE", "2029-01-01"},
	} {
		call := map[string]interface{}{"action": "create_event", "title": "x", "start_time": "2026-12-28T09:15:00",
			"repeat_days": args[0], "repeat_until": args[1]}
		out, _, _, _ := ExpandSteps([]providers.ToolCall{{ID: "c", Name: "android", Arguments: call}})
		_, err := validateCalendarParams("create_event", call)
		if len(out) != 1 || err == nil || !strings.Contains(err.Error(), want) {
			t.Errorf("%s: calls=%d err=%v", want, len(out), err)
		}
	}
}
