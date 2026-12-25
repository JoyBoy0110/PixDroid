package tools

import (
	"encoding/json"
	"fmt"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// The android action "steps" lets the model list every change of a task once; code then runs them.
const (
	stepsAction = "steps"
	maxSteps    = 50
)

// ExpandSteps replaces each android action=steps call by one ordinary call per step, so every check that
// applies to a single call applies to each step. Invalid or oversized calls are left as they are, and
// AndroidTool.Execute explains what is wrong. origin[i] is the index in calls that out[i] came from,
// expanded reports that something was replaced; last that every call was a steps call saying nothing
// else is left to do.
func ExpandSteps(calls []providers.ToolCall) (out []providers.ToolCall, origin []int, expanded, last bool) {
	last = true
	for n, call := range calls {
		steps := parseSteps(call)
		if steps == nil {
			out, origin = append(out, call), append(origin, n)
			last = false
			continue
		}
		expanded = true
		last = last && fmt.Sprint(call.Arguments["last"]) == "true"
		for i, args := range steps {
			raw, _ := json.Marshal(args)
			origin = append(origin, n)
			out = append(out, providers.ToolCall{
				ID:        fmt.Sprintf("%s_%d", call.ID, i+1),
				Type:      "function",
				Name:      call.Name,
				Arguments: args,
				Function:  &providers.FunctionCall{Name: call.Name, Arguments: string(raw)},
			})
		}
	}
	return out, origin, expanded, expanded && last
}

// parseSteps returns the steps of a valid steps call, or nil.
func parseSteps(call providers.ToolCall) []map[string]interface{} {
	if call.Name != "android" || call.Arguments["action"] != stepsAction {
		return nil
	}
	list, _ := call.Arguments["steps"].([]interface{})
	if s, ok := call.Arguments["steps"].(string); ok { // small models send the list as JSON text
		_ = json.Unmarshal([]byte(s), &list)
	}
	if len(list) == 0 || len(list) > maxSteps {
		return nil
	}
	out := make([]map[string]interface{}, 0, len(list))
	for _, v := range list {
		step, ok := v.(map[string]interface{})
		if a, _ := step["action"].(string); !ok || a == "" || a == stepsAction {
			return nil
		}
		delete(step, stepsAction)
		delete(step, "last")
		for _, key := range []string{"event_id", "id"} { // no schema checks a step, so ids may come as numbers
			if n, ok := step[key].(float64); ok {
				step[key] = fmt.Sprintf("%.0f", n)
			}
		}
		out = append(out, step)
	}
	return out
}

// readOnlyActions only look; every other android action changes something.
var readOnlyActions = map[string]bool{
	"search_apps": true, "app_info": true, "screenshot": true, "read_screen": true, "get_ui_tree": true,
	"list_reminders": true, "query_events": true, "list_calendars": true, "search_contacts": true,
	"get_contact_detail": true, "now_playing": true, "search_nearby": true, "get_current_location": true,
	"web_search": true, "clipboard_read": true, "read_notifications": true,
}

// SkippedDeletion is the result of a delete step that was not run after an earlier step failed.
const SkippedDeletion = "Skipped: an earlier step failed, so nothing was deleted."

// IsDeletion reports whether a call deletes something.
func IsDeletion(args map[string]interface{}) bool {
	action, _ := args["action"].(string)
	return strings.HasPrefix(action, "delete")
}

// ChangesSomething reports whether a tool call changes something, as opposed to reading.
func ChangesSomething(name string, args map[string]interface{}) bool {
	action, _ := args["action"].(string)
	switch name {
	case "android":
		return action != "" && !readOnlyActions[action]
	case "send_email", "write_file", "append_file", "edit_file", "copy_file":
		return true
	case "cron":
		return action != "list"
	}
	return false
}

// calendarDone is how the phone's answer begins when a calendar change worked.
var calendarDone = map[string]string{
	"create_event": "Event created", "update_event": "Updated ", "delete_event": "Deleted ",
	"move_events": "Moved ", "add_reminder": "Reminder added",
}

// deviceFailed reads the phone's answer to a change: it sends errors as plain text, with no flag.
func deviceFailed(action, answer string) bool {
	answer = strings.TrimSpace(answer)
	if done, ok := calendarDone[action]; ok {
		return !strings.HasPrefix(answer, done) || strings.HasPrefix(answer, done+"0 ") ||
			strings.Contains(answer, "\nNot moved")
	}
	// Only the part before the first colon: what follows may repeat the user's own words.
	head, _, _ := strings.Cut(strings.ToLower(answer), ":")
	for _, start := range []string{"no ", "error", "several ", "only ", "unknown"} {
		if strings.HasPrefix(head, start) {
			return true
		}
	}
	for _, mark := range []string{"failed", "not granted", "permission denied", "required", "invalid", "could not",
		"cannot", "not sent", "not installed", "did not start", "not found", "cancelled", "already passed",
		"switched this", "not configured"} {
		if strings.Contains(head, mark) {
			return true
		}
	}
	return false
}
