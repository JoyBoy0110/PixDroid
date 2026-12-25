package agent

import (
	"context"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

type stepsProvider struct {
	mockProvider
	calls int
}

func (p *stepsProvider) Chat(context.Context, []providers.Message, []providers.ToolDefinition, string, map[string]interface{}) (*providers.LLMResponse, error) {
	p.calls++
	if p.calls == 3 {
		return &providers.LLMResponse{Content: "All done."}, nil
	}
	action := []string{"delete_event", "create_event"}[p.calls-1]
	return &providers.LLMResponse{ToolCalls: []providers.ToolCall{{ID: action, Name: "android",
		Arguments: map[string]interface{}{"action": action, "title": "x", "start_time": "2026-12-28T09:15:00"}}}}, nil
}

type calendarStub struct{ tools.Tool }

func (calendarStub) Name() string                       { return "android" }
func (calendarStub) Description() string                { return "stub" }
func (calendarStub) Parameters() map[string]interface{} { return map[string]interface{}{} }
func (calendarStub) Execute(_ context.Context, args map[string]interface{}) *tools.ToolResult {
	if args["action"] == "create_event" {
		return &tools.ToolResult{ForLLM: "Event created: x (ID: 1)"}
	}
	return &tools.ToolResult{ForLLM: "Deleted 1 event(s)"}
}

// A create in the middle of a longer task must not end the turn.
func TestFastReplyDoesNotEndMultiStepTask(t *testing.T) {
	cfg := config.DefaultConfig()
	cfg.Agents.Defaults.Workspace, cfg.Agents.Defaults.DataDir = t.TempDir(), t.TempDir()
	p := &stepsProvider{}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), p)
	al.RegisterTool(calendarStub{})
	got, err := al.ProcessDirect(context.Background(), "move it", "k")
	if err != nil || p.calls != 3 || got != "All done." {
		t.Fatalf("calls=%d reply=%q err=%v", p.calls, got, err)
	}
}
