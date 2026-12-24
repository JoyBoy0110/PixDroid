package agent

import (
	"context"
	"errors"
	"fmt"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

type downProvider struct{ mockProvider }

func (downProvider) Chat(context.Context, []providers.Message, []providers.ToolDefinition, string, map[string]interface{}) (*providers.LLMResponse, error) {
	return nil, errors.New("model is down")
}

func TestFailedSummaryKeepsHistory(t *testing.T) {
	cfg := config.DefaultConfig()
	cfg.Agents.Defaults.Workspace, cfg.Agents.Defaults.DataDir = t.TempDir(), t.TempDir()
	al := NewAgentLoop(cfg, bus.NewMessageBus(), &downProvider{})
	for i := 0; i < 14; i++ {
		al.sessions.AddMessage("k", "user", fmt.Sprint(i))
	}
	al.sessions.SetSummary("k", "old summary")
	al.summarizeSession("k")
	if n, s := len(al.sessions.GetHistory("k")), al.sessions.GetSummary("k"); n != 14 || s != "old summary" {
		t.Fatalf("history %d, summary %q", n, s)
	}
}
