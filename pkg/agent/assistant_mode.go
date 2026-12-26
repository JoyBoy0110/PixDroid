package agent

import (
	"context"
	"encoding/json"
	"sort"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/i18n"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

// assistantMode is the mode the app says is active for one message (driving, workout, ...).
type assistantMode struct {
	Name       string   `json:"name"`
	ScreenFree bool     `json:"screen_free,omitempty"` // the user cannot look at the screen
	Tone       string   `json:"tone,omitempty"`
	Off        []string `json:"off,omitempty"`    // switched-off tool categories
	Model      string   `json:"model,omitempty"`  // saved model to try first
	Length     string   `json:"length,omitempty"` // "shorter", "longer" or ""
	Why        string   `json:"why,omitempty"`    // with no Name: "off", "no_auto" or "no_match"
}

const (
	modeMetadataKey = "assistant_mode"
	maxModeName     = 40
	maxModeTone     = 800
)

type modeCtxKey struct{}

func parseAssistantMode(metadata map[string]string) (assistantMode, bool) {
	var m assistantMode
	if raw := metadata[modeMetadataKey]; raw == "" || json.Unmarshal([]byte(raw), &m) != nil {
		return assistantMode{}, false
	}
	m.Name = clipRunes(strings.Join(strings.Fields(m.Name), " "), maxModeName)
	m.Tone = clipRunes(strings.TrimSpace(m.Tone), maxModeTone)
	return m, m.Name != ""
}

var modePhrases = []string{
	"what mode are you", "which mode are you", "mode are you in", "what mode is on", "which mode is on",
	"what is your mode", "what's your mode", "your current mode", "באיזה מוד", "איזה מוד", "באיזה מצב אתה",
}

// modeReply answers "what mode are you in" from what the app sent, with no LLM call: with no mode
// on, the model is told nothing about modes and would make one up.
func modeReply(locale string, metadata map[string]string, text string) (string, bool) {
	var m assistantMode
	t := strings.ToLower(strings.TrimSpace(text))
	if len(strings.Fields(t)) > 9 {
		return "", false
	}
	_ = json.Unmarshal([]byte(metadata[modeMetadataKey]), &m) // nothing sent is the same as no mode
	for _, p := range modePhrases {
		if !strings.Contains(t, p) {
			continue
		}
		if name, ok := parseAssistantMode(metadata); ok {
			return i18n.Tf(locale, "agent.mode_on", name.Name), true
		}
		switch m.Why {
		case "off", "no_auto", "no_match":
			return i18n.T(locale, "agent.mode_none_"+m.Why), true
		}
		return i18n.T(locale, "agent.mode_none"), true
	}
	return "", false
}

func clipRunes(s string, max int) string {
	if r := []rune(s); len(r) > max {
		return string(r[:max])
	}
	return s
}

func (m assistantMode) blocked() tools.Blocked {
	b := tools.Blocked{}
	for _, c := range m.Off {
		b[c] = true
	}
	return b
}

// withAssistantMode puts the mode, its switched-off tools and its model on the request context.
func withAssistantMode(ctx context.Context, metadata map[string]string) context.Context {
	m, ok := parseAssistantMode(metadata)
	if !ok {
		return ctx
	}
	ctx = context.WithValue(ctx, modeCtxKey{}, m)
	ctx = tools.WithBlocked(ctx, m.blocked())
	return providers.WithPreferred(ctx, m.Model)
}

func (m assistantMode) prompt() string {
	var b strings.Builder
	b.WriteString("\n\n## Assistant mode: " + m.Name + "\nThis mode is on now. It never overrides safety rules.\n")
	if m.ScreenFree {
		b.WriteString("- The user cannot look at the screen. Answer in short spoken sentences, without lists, tables, links or markdown.\n" +
			"- If a request needs looking at the screen, advise against it for now and offer to read it aloud or do it later. " +
			"Maps and navigation are fine. Advise, but leave the decision to the user.\n")
	}
	if m.Tone != "" {
		b.WriteString("- Tone and expertise: " + m.Tone + "\n")
	}
	switch m.Length {
	case "shorter":
		b.WriteString("- Keep replies shorter than usual.\n")
	case "longer":
		b.WriteString("- Give fuller, more detailed replies than usual.\n")
	}
	if len(m.Off) > 0 {
		off := append([]string(nil), m.Off...)
		sort.Strings(off)
		b.WriteString("- Switched off in this mode: " + strings.Join(off, ", ") + ". If asked for one of these, say the mode has it off.\n")
	}
	return strings.TrimRight(b.String(), "\n")
}

// applyAssistantMode adds the mode's rules to the system prompt, before the clock so the part
// above stays a stable, cacheable prefix.
func applyAssistantMode(ctx context.Context, messages []providers.Message) {
	m, ok := ctx.Value(modeCtxKey{}).(assistantMode)
	if !ok || len(messages) == 0 || messages[0].Role != "system" {
		return
	}
	insertBeforeClock(messages, m.prompt())
}

// modeToolDefs drops the tools the active mode switched off from what the model is offered.
func (al *AgentLoop) modeToolDefs(ctx context.Context) []providers.ToolDefinition {
	blocked := tools.BlockedFrom(ctx)
	at, hasAndroid := al.androidTool()
	if hasAndroid {
		at.SetBlocked(blocked)
	}
	defs := al.tools.ToProviderDefs()
	if len(blocked) == 0 {
		return defs
	}
	out := defs[:0]
	for _, d := range defs {
		name := d.Function.Name
		if name == "android" {
			if hasAndroid && !at.HasActions() {
				continue
			}
		} else if blocked.Refuses(name, nil) {
			continue
		}
		out = append(out, d)
	}
	return out
}
