package agent

import (
	"strings"
)

// fastActions are simple device actions whose tool result already says what happened
// ("Alarm set for 07:00"). Waiting for the model to rephrase that costs a whole extra LLM
// round trip (0.5s on a good day, 20s+ on a bad one), so the result is used as the reply.
var fastActions = map[string]bool{
	"set_alarm": true, "set_timer": true, "dismiss_alarm": true,
	"call": true, "dial": true,
	"media_play_pause": true, "media_next": true, "media_previous": true,
	"flashlight": true, "set_volume": true, "set_ringer_mode": true, "set_dnd": true, "set_brightness": true,
}

const maxFastReplyChars = 140

// fastReplyFor returns the text to show the user for one successful tool call, or false if
// the model should write the reply (errors, long or multi-line results, other tools).
func fastReplyFor(toolName string, args map[string]interface{}, result string, isError bool) (string, bool) {
	if toolName != "android" || isError {
		return "", false
	}
	action, _ := args["action"].(string)
	if !fastActions[action] {
		return "", false
	}
	r := strings.TrimSpace(result)
	if r == "" || strings.ContainsAny(r, "\n\r") || len([]rune(r)) > maxFastReplyChars {
		return "", false
	}
	low := strings.ToLower(r)
	// Results that ask the model to do something or report a problem must go back to the model.
	for _, bad := range []string{"error", "failed", "required", "not granted", "permission", "tell the user", "do not", "unknown", "cannot", "could not"} {
		if strings.Contains(low, bad) {
			return "", false
		}
	}
	return r, true
}
