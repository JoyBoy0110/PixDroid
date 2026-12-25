package agent

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

// scriptProvider answers with the scripted replies, then fails; it remembers what it was sent.
type scriptProvider struct {
	mockProvider
	replies []*providers.LLMResponse
	seen    [][]providers.Message
}

func (p *scriptProvider) Chat(_ context.Context, m []providers.Message, _ []providers.ToolDefinition, _ string, _ map[string]interface{}) (*providers.LLMResponse, error) {
	p.seen = append(p.seen, append([]providers.Message(nil), m...))
	if len(p.seen) > len(p.replies) {
		return nil, errors.New("503 unavailable")
	}
	return p.replies[len(p.seen)-1], nil
}

// phoneStub records the actions run and fails any event titled "bad".
type phoneStub struct {
	calendarStub
	ran *[]string
}

func (s phoneStub) Execute(_ context.Context, args map[string]interface{}) *tools.ToolResult {
	*s.ran = append(*s.ran, fmt.Sprint(args["action"]))
	if args["title"] == "bad" {
		return tools.ErrorResult("Failed to create event: nope")
	}
	return &tools.ToolResult{ForLLM: "Event created: x (ID: 1)"}
}

func stepsReply(last bool, titles ...string) *providers.LLMResponse {
	var steps []interface{}
	for _, title := range titles {
		action := "create_event"
		if title == "-" {
			action = "delete_event"
		}
		steps = append(steps, map[string]interface{}{"action": action, "title": title, "start_time": "2026-12-28T09:15:00"})
	}
	return &providers.LLMResponse{ToolCalls: []providers.ToolCall{{ID: "s" + titles[0], Name: "android",
		Arguments: map[string]interface{}{"action": "steps", "steps": steps, "last": last}}}}
}

func runSteps(t *testing.T, maxRounds int, replies ...*providers.LLMResponse) (string, *scriptProvider, []string, *AgentLoop) {
	t.Helper()
	cfg := testConfig(t)
	if maxRounds > 0 {
		cfg.Agents.Defaults.MaxToolIterations = maxRounds
	}
	p := &scriptProvider{replies: replies}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), p)
	var ran []string
	al.RegisterTool(phoneStub{ran: &ran})
	got, err := al.ProcessDirect(context.Background(), "do it", "k")
	if err != nil {
		t.Fatal(err)
	}
	return got, p, ran, al
}

func TestStepsRunWithOneModelCall(t *testing.T) {
	got, p, ran, _ := runSteps(t, 0, stepsReply(true, "a", "b", "c", "d", "e", "-"))
	if len(p.seen) != 1 || strings.Join(ran, ",") != "create_event,create_event,create_event,create_event,create_event,delete_event" {
		t.Fatalf("calls=%d ran=%v", len(p.seen), ran)
	}
	if !strings.HasPrefix(got, "Done: 6 of 6.") || !strings.Contains(got, "and 1 more") {
		t.Fatalf("reply = %q", got)
	}
}

func TestFailedStepStopsLaterDeletes(t *testing.T) {
	got, p, ran, _ := runSteps(t, 0, stepsReply(true, "bad", "-", "b"), &providers.LLMResponse{Content: "One failed."})
	if len(p.seen) != 2 || got != "One failed." || strings.Join(ran, ",") != "create_event,create_event" {
		t.Fatalf("calls=%d reply=%q ran=%v", len(p.seen), got, ran)
	}
}

func TestModelFailureMidTaskReportsFromLedger(t *testing.T) {
	got, p, _, al := runSteps(t, 0, stepsReply(false, "bad", "a", "-"), stepsReply(false, "b"))
	for _, want := range []string{"2 of 4 steps done.", "Not done: create event bad", "delete event -", "No model was free"} {
		if !strings.Contains(got, want) {
			t.Errorf("reply %q lacks %q", got, want)
		}
	}
	last := p.seen[1][len(p.seen[1])-1]
	if last.Role != "tool" || !strings.Contains(last.Content, "[Progress this turn: done: create event a") {
		t.Errorf("progress note missing: %q", last.Content)
	}
	for _, m := range al.sessions.GetHistory("k") {
		if strings.Contains(m.Content, "[Progress") {
			t.Errorf("progress note was saved: %q", m.Content)
		}
	}
}

func TestOutOfRoundsReportsFromLedger(t *testing.T) {
	got, _, _, _ := runSteps(t, 1, stepsReply(false, "bad", "a"))
	if !strings.HasPrefix(got, "1 of 2 steps done.") || !strings.Contains(got, "I stopped after 1 rounds") {
		t.Fatalf("reply = %q", got)
	}
}

func TestSwitchedOffCategoryIsRefusedInsideSteps(t *testing.T) {
	cfg := testConfig(t)
	cfg.Tools.Android.Enabled, cfg.Tools.Android.Calendar.Enabled = true, false
	p := &scriptProvider{replies: []*providers.LLMResponse{stepsReply(true, "a"), {Content: "Off."}}}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), p)
	if _, err := al.ProcessDirectWithChannel(context.Background(), "do it", "k", "websocket", "c"); err != nil {
		t.Fatal(err)
	}
	if len(p.seen) != 2 || !strings.Contains(p.seen[1][len(p.seen[1])-1].Content, "unknown action: create_event") {
		t.Fatalf("calls=%d last=%q", len(p.seen), p.seen[len(p.seen)-1][len(p.seen[len(p.seen)-1])-1].Content)
	}
}

// Steps not marked last must go back to the model even when each one has an instant reply.
func TestUnfinishedStepsDoNotEndTheTurn(t *testing.T) {
	got, p, _, _ := runSteps(t, 0, stepsReply(false, "a", "b"), &providers.LLMResponse{Content: "All of it is done."})
	if len(p.seen) != 2 || got != "All of it is done." {
		t.Fatalf("calls=%d reply=%q", len(p.seen), got)
	}
}
