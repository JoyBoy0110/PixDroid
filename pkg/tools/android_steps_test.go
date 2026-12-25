package tools

import (
	"encoding/json"
	"strings"
	"testing"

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
