package agent

import (
	"regexp"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/i18n"
)

// fastActions are simple device actions whose tool result already says what happened
// ("Alarm set for 07:00"). Waiting for the model to rephrase that costs a whole extra LLM
// round trip (0.5s on a good day, 20s+ on a bad one), so the result is used as the reply.
var fastActions = map[string]bool{
	"set_alarm": true, "set_timer": true, "dismiss_alarm": true, "set_reminder": true, "delete_reminder": true,
	"call": true, "dial": true,
	"media_play_pause": true, "media_next": true, "media_previous": true,
	"navigate": true, "play_music_search": true, "send_whatsapp": true,
	"flashlight": true, "set_volume": true, "set_ringer_mode": true, "set_dnd": true, "set_brightness": true,
}

const maxFastReplyChars = 140

// fastReplyFor returns the text to show the user for one successful tool call, or false if
// the model should write the reply (errors, long or multi-line results, other tools).
func fastReplyFor(toolName string, args map[string]interface{}, result string, isError bool) (string, bool) {
	if isError {
		return "", false
	}
	switch toolName {
	case "android":
		action, _ := args["action"].(string)
		if action == "create_event" && strings.HasPrefix(strings.TrimSpace(result), "Event created") {
			return eventAddedReply(args)
		}
		if !fastActions[action] {
			return "", false
		}
	case "send_email":
		// "Email sent to a@b.com." already says everything; the model has nothing to add.
		if !strings.HasPrefix(strings.TrimSpace(result), "Email sent") {
			return "", false
		}
	default:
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

// Words that ask for a change. A lookup made on the way to one must not end the turn with a list of events.
// A miss only costs the instant reply or keeps the lookup's list, so the list stays short.
var (
	reChangeWord = regexp.MustCompile(`(?i)\b(delete|remove|cancel|clear|move|reschedule|postpone|change|update|rename|add|create|set|copy)\b`)
	changeStems  = []string{"מחק", "למחוק", "בטל", "הזז", "זיז", "העבר", "עביר", "לשנות", "תשנה", "דחה", "לדחות", "הוסף", "וסיף",
		"削除", "消して", "移動", "変更", "キャンセル", "追加"}
)

func asksForChange(text string) bool {
	if reChangeWord.MatchString(text) {
		return true
	}
	for _, stem := range changeStems {
		if strings.Contains(text, stem) {
			return true
		}
	}
	return false
}

// fastCalendarReply answers a successful calendar lookup in the app with a short lead-in, because the
// app shows the events as a day view next to it. Other channels and empty results go back to the model.
func fastCalendarReply(locale, channel, inputMode string, events []cardEvent, wasQuery bool) (string, bool) {
	if !wasQuery || channel != "websocket" || len(events) == 0 {
		return "", false
	}
	// Voice and the overlay have no day view, so they get what/when/how long in words.
	if inputMode == "voice" || inputMode == "assistant" {
		return spokenEvents(locale, events), true
	}
	if len(events) == 1 {
		return i18n.T(locale, "agent.events_one"), true
	}
	return i18n.Tf(locale, "agent.events_many", len(events)), true
}
