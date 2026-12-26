package agent

import (
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/i18n"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// shortLLMError turns a long provider failure into one short line the user can act on.
// The full text stays in the debug log. Errors that did not come from the model are returned as is.
func shortLLMError(locale string, err error) string {
	msg := err.Error()
	if strings.Contains(msg, providers.ErrNoVisionModel.Error()) {
		return i18n.T(locale, "agent.err_no_vision")
	}
	if i := strings.Index(msg, "vision models failed: "); i >= 0 {
		why := msg[i+len("vision models failed: "):]
		if j := strings.LastIndex(why, " ["); j >= 0 {
			why = why[:j]
		}
		return i18n.Tf(locale, "agent.err_vision", why)
	}
	if !strings.Contains(msg, "LLM call failed") {
		return "Error: " + msg
	}
	low := strings.ToLower(msg)
	has := func(words ...string) bool {
		for _, w := range words {
			if strings.Contains(low, w) {
				return true
			}
		}
		return false
	}
	switch {
	case has("rate_limit", "rate limit", "429", "413", "quota", "tokens per", "too large", "context length"):
		return i18n.T(locale, "agent.err_tokens")
	case has("401", "403", "unauthorized", "api key", "api_key", "authentication", "permission_denied"):
		return i18n.T(locale, "agent.err_key")
	case has("timeout", "deadline", "502", "503", "504", "overloaded", "unavailable", "connection", "no such host", "eof"):
		return i18n.T(locale, "agent.err_down")
	}
	return i18n.T(locale, "agent.err_generic")
}
