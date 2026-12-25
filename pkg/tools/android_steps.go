package tools

import (
	"encoding/json"
	"fmt"
	"strings"
	"time"
	"unicode"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// The android action "steps" lets the model list every change of a task once; code then runs them.
const (
	stepsAction = "steps"
	maxSteps    = 50
)

// ExpandSteps replaces each android action=steps call by one ordinary call per step, and each repeating
// create_event by one call per date, so every check that applies to a single call applies to each of
// them. Invalid or oversized calls are left as they are, and AndroidTool.Execute explains what is wrong. origin[i] is the index in calls that out[i] came from,
// expanded reports that something was replaced; last that every call was a steps call saying nothing
// else is left to do.
func ExpandSteps(calls []providers.ToolCall) (out []providers.ToolCall, origin []int, expanded, last bool) {
	last = true
	for n, call := range calls {
		steps := parseSteps(call)
		isSteps := steps != nil
		if isSteps {
			expanded = true
			last = last && fmt.Sprint(call.Arguments["last"]) == "true"
		} else {
			last = false
			if call.Name != "android" || call.Arguments["action"] != "create_event" || !hasRepeat(call.Arguments) {
				out, origin = append(out, call), append(origin, n)
				continue
			}
			steps = []map[string]interface{}{call.Arguments}
		}
		var list []map[string]interface{}
		replaced := isSteps
		for _, args := range steps {
			if args["action"] == "create_event" && hasRepeat(args) {
				if events, err := expandRepeat(args); err == nil && len(out)+len(list)+len(events) <= maxRepeatEvents {
					list, replaced = append(list, events...), true
					continue
				}
			}
			list = append(list, args)
		}
		if !replaced {
			out, origin = append(out, call), append(origin, n)
			continue
		}
		for i, args := range list {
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

// maxRepeatEvents limits how many events one repeat, and one reply, may expand to.
const maxRepeatEvents = 100

var repeatDayNames = func() map[string]time.Weekday {
	m := map[string]time.Weekday{}
	for d := time.Sunday; d <= time.Saturday; d++ {
		name := strings.ToLower(d.String())
		m[name], m[name[:3]], m[name[:2]] = d, d, d
	}
	return m
}()

func hasRepeat(args map[string]interface{}) bool {
	for _, key := range []string{"repeat_days", "repeat_until"} {
		if v := args[key]; v != nil && v != "" {
			return true
		}
	}
	return false
}

// expandRepeat turns a create_event with repeat_days and repeat_until into one create_event per date.
// Code works out the dates because models get them wrong. Weekly only; every date is its own event.
func expandRepeat(args map[string]interface{}) ([]map[string]interface{}, error) {
	raw := ""
	if v := args["repeat_days"]; v != nil {
		raw = fmt.Sprint(v) // a string, or a JSON array from some models
	}
	days := map[time.Weekday]bool{}
	for _, name := range strings.FieldsFunc(strings.ToLower(raw), func(r rune) bool { return !unicode.IsLetter(r) }) {
		d, ok := repeatDayNames[name]
		if !ok {
			return nil, fmt.Errorf("repeat_days: unknown day %q, use e.g. MO,WE", name)
		}
		days[d] = true
	}
	if len(days) == 0 {
		return nil, fmt.Errorf("repeat_days is required with repeat_until, e.g. MO,WE")
	}
	until, ok := parseEventTime(toString(args["repeat_until"]))
	if t, err := time.Parse(time.RFC3339, toString(args["repeat_until"])); !ok && err == nil {
		until, ok = t, true
	}
	if !ok {
		return nil, fmt.Errorf("repeat_until is required with repeat_days: ask the user until when (a date, e.g. 2027-02-18)")
	}
	start, ok := parseEventTime(toString(args["start_time"]))
	if !ok {
		return nil, fmt.Errorf("create_event requires start_time in ISO 8601 format")
	}
	date := func(t time.Time) time.Time { return time.Date(t.Year(), t.Month(), t.Day(), 0, 0, 0, 0, time.UTC) }
	first, last := date(start), date(until)
	if last.Before(first) {
		return nil, fmt.Errorf("repeat_until is before start_time")
	}

	// How many days after its start date each event ends, and at what time.
	allDay, _ := toBool(args["all_day"])
	var end time.Time
	endDays, hasEnd := 0, false
	if s := toString(args["end_time"]); s != "" {
		if end, ok = parseEventTime(s); !ok {
			return nil, fmt.Errorf("end_time must be in ISO 8601 format")
		}
		endDays, hasEnd = int(date(end).Sub(first)/(24*time.Hour)), true
		if !allDay && end.Sub(start) >= 24*time.Hour {
			endDays = 0 // the model put the end of the series here: only its time of day counts
		}
		if !allDay && endDays == 0 && end.Hour()*60+end.Minute() <= start.Hour()*60+start.Minute() {
			hasEnd = false
		}
	}
	if allDay {
		_, normalized := normalizeAllDay(toString(args["start_time"]), toString(args["end_time"]))
		e, _ := parseEventTime(normalized)
		endDays, end, hasEnd = int(date(e).Sub(first)/(24*time.Hour)), e, true
		if endDays > 7 { // longer than the week between repeats: that was the end of the series
			endDays = 1
		}
	}

	const f = "2006-01-02T15:04:05"
	at := func(day, clock time.Time) string {
		return time.Date(day.Year(), day.Month(), day.Day(), clock.Hour(), clock.Minute(), clock.Second(), 0, time.Local).Format(f)
	}
	var out []map[string]interface{}
	for d := first; !d.After(last); d = d.AddDate(0, 0, 1) {
		if !days[d.Weekday()] {
			continue
		}
		if len(out) == maxRepeatEvents {
			return nil, fmt.Errorf("repeat gives more than %d events: ask the user for an earlier repeat_until", maxRepeatEvents)
		}
		ev := make(map[string]interface{}, len(args))
		for k, v := range args {
			if k != "repeat_days" && k != "repeat_until" {
				ev[k] = v
			}
		}
		ev["start_time"] = at(d, start)
		delete(ev, "end_time")
		if hasEnd {
			ev["end_time"] = at(d.AddDate(0, 0, endDays), end)
		}
		out = append(out, ev)
	}
	if len(out) == 0 {
		return nil, fmt.Errorf("no date from start_time to repeat_until falls on repeat_days")
	}
	return out, nil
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
