package agent

import (
	"strings"
	"time"
	"unicode/utf8"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// oldResultRunes is what stays of a tool result from an earlier turn: enough to remember what it was,
// without paying for a whole web page or mail again on every follow-up.
const oldResultRunes = 600

// trimOldToolResults shortens tool results of earlier turns in the outgoing copy. keepLast says the
// current user message is already in history, so results after it belong to this turn.
func trimOldToolResults(history []providers.Message, keepLast bool) []providers.Message {
	end := len(history)
	if keepLast {
		for end > 0 && history[end-1].Role != "user" {
			end--
		}
	}
	out := append([]providers.Message(nil), history...)
	for i := 0; i < end; i++ {
		if out[i].Role == "tool" && utf8.RuneCountInString(out[i].Content) > oldResultRunes {
			out[i].Content = clipRunes(out[i].Content, oldResultRunes) + "\n[older result shortened; call the tool again for the rest]"
		}
	}
	return out
}

// withClock puts the time in front of the latest user message of the outgoing copy. It changes every
// minute, so keeping it out of the system prompt leaves the prompt and history cacheable.
func withClock(messages []providers.Message, now time.Time) []providers.Message {
	for i := len(messages) - 1; i >= 0; i-- {
		if messages[i].Role != "user" {
			continue
		}
		out := append([]providers.Message(nil), messages...)
		out[i].Content = "[Current time: " + now.Format("2006-01-02 15:04 MST (Monday)") +
			"\nNext 14 days: " + upcomingDays(now) +
			"\nTake dates from this list; never count weekdays yourself.]\n" + out[i].Content
		return out
	}
	return messages
}

// tooLarge reports a request the provider refused for its size (HTTP 413), which small plans answer long
// before the model's context window is full.
func tooLarge(errMsg string) bool {
	return strings.Contains(errMsg, "413") || strings.Contains(errMsg, "request too large") || strings.Contains(errMsg, "entity too large")
}

// shrinkOutgoing drops older turns from one request without touching the saved chat: the system prompt
// and everything from the latest user message on stay, with every tool result shortened.
func shrinkOutgoing(messages []providers.Message) []providers.Message {
	last := len(messages) - 1
	for last > 0 && messages[last].Role != "user" {
		last--
	}
	if last <= 0 {
		return messages
	}
	out := []providers.Message{messages[0]}
	for _, m := range messages[last:] {
		if m.Role == "tool" && utf8.RuneCountInString(m.Content) > 4*oldResultRunes {
			m.Content = clipRunes(m.Content, 4*oldResultRunes) + "\n[shortened to fit the model]"
		}
		out = append(out, m)
	}
	return out
}
