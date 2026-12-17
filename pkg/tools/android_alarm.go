package tools

import (
	"fmt"
	"strings"
)

func init() {
	registerCategoryValidator(validateAlarmParams,
		"set_alarm", "set_timer", "dismiss_alarm", "show_alarms",
		"set_reminder", "list_reminders", "delete_reminder")
}

func validateAlarmParams(action string, args map[string]interface{}) (map[string]interface{}, error) {
	params := make(map[string]interface{})

	switch action {
	case "set_alarm":
		hour, hOk := toInt(args["hour"])
		minute, mOk := toInt(args["minute"])
		if !hOk || !mOk {
			return nil, fmt.Errorf("set_alarm requires hour and minute")
		}
		if hour < 0 || hour > 23 {
			return nil, fmt.Errorf("set_alarm: hour must be 0-23, got %d", hour)
		}
		if minute < 0 || minute > 59 {
			return nil, fmt.Errorf("set_alarm: minute must be 0-59, got %d", minute)
		}
		params["hour"] = hour
		params["minute"] = minute
		if msg := toString(args["message"]); msg != "" {
			params["message"] = msg
		}
		if days := toString(args["days"]); days != "" {
			params["days"] = days
		}

	case "set_timer":
		duration, ok := toInt(args["duration_seconds"])
		if !ok || duration < 1 || duration > 86400 {
			return nil, fmt.Errorf("set_timer: duration_seconds must be 1-86400")
		}
		params["duration_seconds"] = duration
		if msg := toString(args["message"]); msg != "" {
			params["message"] = msg
		}

	case "set_reminder":
		text := strings.TrimSpace(toString(args["text"]))
		if text == "" {
			text = "Reminder" // "remind me in 5 minutes" has no subject
		}
		params["text"] = text
		if t := strings.TrimSpace(toString(args["time"])); t != "" {
			params["time"] = t
		} else if m, ok := toInt(args["in_minutes"]); ok && m >= 1 && m <= 60*24*365 {
			params["in_minutes"] = m
		} else {
			return nil, fmt.Errorf("set_reminder requires time (ISO 8601 local) or in_minutes")
		}
		if r := toString(args["repeat"]); r != "" {
			switch r {
			case "none", "daily", "weekly", "weekdays":
				params["repeat"] = r
			default:
				return nil, fmt.Errorf("set_reminder: repeat must be none, daily, weekly or weekdays")
			}
		}

	case "list_reminders":
		// No params needed

	case "delete_reminder":
		id, match := strings.TrimSpace(toString(args["id"])), strings.TrimSpace(toString(args["match"]))
		if id == "" && match == "" {
			return nil, fmt.Errorf("delete_reminder requires id or match")
		}
		if id != "" {
			params["id"] = id
		}
		if match != "" {
			params["match"] = match
		}

	case "dismiss_alarm":
		// No params needed

	case "show_alarms":
		// No params needed
	}

	return params, nil
}
