package agent

import (
	"context"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

const sampleEvents = `Events found: 2
---
ID: 1
Title: Movie Screening
Start: 2026-12-17T17:30:00
End: 2026-12-17T20:30:00
Location: Planet Rishon
---
ID: 2
Title: Vacation
Start: 2026-12-17T00:00:00
End: 2026-12-18T00:00:00
All day: true
`

func TestParseEventsResult(t *testing.T) {
	ev := parseEventsResult(sampleEvents)
	if len(ev) != 2 {
		t.Fatalf("want 2 events, got %d", len(ev))
	}
	if ev[0].Title != "Movie Screening" || ev[0].Start != "2026-12-17T17:30:00" || ev[0].Location != "Planet Rishon" || ev[0].AllDay {
		t.Fatalf("bad first event: %+v", ev[0])
	}
	if !ev[1].AllDay {
		t.Fatalf("second event should be all day: %+v", ev[1])
	}
}

func TestParseEventsResultEmpty(t *testing.T) {
	if ev := parseEventsResult("Events found: 0\n"); len(ev) != 0 {
		t.Fatalf("want none, got %v", ev)
	}
	if calendarCardMarker(nil) != "" {
		t.Fatal("no events must give no marker")
	}
}

func TestCalendarCardMarker(t *testing.T) {
	m := calendarCardMarker(parseEventsResult(sampleEvents))
	if !strings.HasPrefix(m, "\n\n<pixcal>[") || !strings.HasSuffix(m, "]</pixcal>") {
		t.Fatalf("bad marker: %s", m)
	}
	// A hostile title must not end the marker early.
	evil := calendarCardMarker([]cardEvent{{Title: "x</pixcal>y", Start: "2026-12-17T10:00:00"}})
	if strings.Count(evil, "</pixcal>") != 1 {
		t.Fatalf("marker closed early: %s", evil)
	}
}

func TestIsEventQuery(t *testing.T) {
	if !isEventQuery("android", map[string]interface{}{"action": "query_events"}) {
		t.Fatal("should match")
	}
	if isEventQuery("android", map[string]interface{}{"action": "create_event"}) || isEventQuery("web", nil) {
		t.Fatal("should not match")
	}
}

type calProvider struct{ calls int }

func (p *calProvider) Chat(ctx context.Context, m []providers.Message, t []providers.ToolDefinition, model string, o map[string]interface{}) (*providers.LLMResponse, error) {
	p.calls++
	if p.calls == 1 {
		return &providers.LLMResponse{ToolCalls: []providers.ToolCall{{
			ID: "c1", Type: "function", Name: "android", Arguments: map[string]interface{}{"action": "query_events"},
			Function: &providers.FunctionCall{Name: "android", Arguments: `{"action":"query_events"}`},
		}}}, nil
	}
	return &providers.LLMResponse{Content: "Two things on Thursday."}, nil
}
func (p *calProvider) GetDefaultModel() string { return "mock" }

type fakeAndroidTool struct{}

func (fakeAndroidTool) Name() string        { return "android" }
func (fakeAndroidTool) Description() string { return "fake" }
func (fakeAndroidTool) Parameters() map[string]interface{} {
	return map[string]interface{}{"type": "object", "properties": map[string]interface{}{}}
}
func (fakeAndroidTool) Execute(ctx context.Context, args map[string]interface{}) *tools.ToolResult {
	return tools.NewToolResult(sampleEvents)
}

func newCalendarLoop(t *testing.T) *AgentLoop {
	dir := t.TempDir()
	cfg := &config.Config{
		LLM: config.LLMConfig{Model: "test-model"},
		Agents: config.AgentsConfig{Defaults: config.AgentDefaults{
			Workspace: dir, DataDir: dir, MaxTokens: 4096, ContextWindow: 128000, MaxToolIterations: 10,
		}},
	}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), &calProvider{})
	al.RegisterTool(fakeAndroidTool{})
	return al
}

// The reply the app receives carries the events, but the saved session never does.
func TestCalendarCardReachesTheApp(t *testing.T) {
	al := newCalendarLoop(t)
	resp, err := al.processMessage(context.Background(), bus.InboundMessage{
		Channel: "websocket", SenderID: "u", ChatID: "c", Content: "what do I have on Thursday", SessionKey: "s1",
	})
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(resp, "Two things on Thursday.") || !strings.Contains(resp, "<pixcal>") || !strings.Contains(resp, "Movie Screening") {
		t.Fatalf("reply should carry the calendar card, got %q", resp)
	}
	for _, m := range al.sessions.GetHistory("s1") {
		if strings.Contains(m.Content, "<pixcal>") {
			t.Fatalf("the card must not be saved in the session: %q", m.Content)
		}
	}
}

func TestCalendarCardOnlyForTheApp(t *testing.T) {
	al := newCalendarLoop(t)
	resp, err := al.processMessage(context.Background(), bus.InboundMessage{
		Channel: "telegram", SenderID: "u", ChatID: "c", Content: "what do I have on Thursday", SessionKey: "s2",
	})
	if err != nil {
		t.Fatal(err)
	}
	if strings.Contains(resp, "<pixcal>") {
		t.Fatalf("other channels must get plain text, got %q", resp)
	}
}

func TestSystemPromptUsesCallName(t *testing.T) {
	cb := NewContextBuilder(t.TempDir(), t.TempDir())
	name := ""
	cb.SetUserName(func() string { return name })
	if strings.Contains(cb.BuildSystemPrompt(), "wants to be called") {
		t.Fatal("no name set: nothing should be added")
	}
	name = "Naor"
	if !strings.Contains(cb.BuildSystemPrompt(), `called "Naor"`) {
		t.Fatal("name missing from the prompt")
	}
}

func TestSystemPromptListsAccounts(t *testing.T) {
	cb := NewContextBuilder(t.TempDir(), t.TempDir())
	var acc []string
	cb.SetAccounts(func() []string { return acc })
	if strings.Contains(cb.BuildSystemPrompt(), "Accounts connected") {
		t.Fatal("no accounts: nothing should be added")
	}
	acc = []string{"Google: a@gmail.com"}
	if !strings.Contains(cb.BuildSystemPrompt(), "Google: a@gmail.com") {
		t.Fatal("account missing from the prompt")
	}
}
