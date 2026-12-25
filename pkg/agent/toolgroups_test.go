package agent

import (
	"context"
	"errors"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

func testConfig(t *testing.T) *config.Config {
	cfg := config.DefaultConfig()
	cfg.Agents.Defaults.Workspace, cfg.Agents.Defaults.DataDir = t.TempDir(), t.TempDir()
	return cfg
}

func TestOptionalToolGroups(t *testing.T) {
	al := NewAgentLoop(testConfig(t), bus.NewMessageBus(), &mockProvider{})
	offered := func(text string, extra ...providers.Message) string {
		msgs := append([]providers.Message{{Role: "user", Content: text}}, extra...)
		al.focusAndroidTools(msgs, nil)
		return "," + toolDefNames(focusToolGroups(msgs, al.modeToolDefs(context.Background()))) + ","
	}
	has := func(got string, names ...string) {
		t.Helper()
		for _, n := range names {
			want := !strings.HasPrefix(n, "!")
			if n = strings.TrimPrefix(n, "!"); strings.Contains(got, ","+n+",") != want {
				t.Errorf("%s: want offered=%v in %s", n, want, got)
			}
		}
	}
	has(offered("add a meeting tomorrow at 9"), "android", "web_fetch", "memory", "!send_email", "!read_email", "!read_file", "!user", "!spawn")
	has(offered("add the event from the mail attachment tomorrow"), "read_email", "open_email_attachment", "!read_file")
	has(offered("what is 1+1"), "send_email", "read_file", "user", "spawn", "subagent")
	used := providers.Message{Role: "assistant", ToolCalls: []providers.ToolCall{{Function: &providers.FunctionCall{Name: "read_file"}}}}
	has(offered("add a meeting tomorrow at 9", used), "read_file", "list_dir", "!user")
}

// unofferedProvider rejects the first request the way Groq does when a hidden tool is called.
type unofferedProvider struct {
	mockProvider
	offered []int
}

func (p *unofferedProvider) Chat(_ context.Context, _ []providers.Message, defs []providers.ToolDefinition, _ string, _ map[string]interface{}) (*providers.LLMResponse, error) {
	p.offered = append(p.offered, len(defs))
	if len(p.offered) == 1 {
		return nil, errors.New("400 tool_use_failed: attempted to call tool 'send_email' which was not in request.tools")
	}
	return &providers.LLMResponse{Content: "ok"}, nil
}

func TestUnofferedToolCallRetriesWithAllTools(t *testing.T) {
	p := &unofferedProvider{}
	al := NewAgentLoop(testConfig(t), bus.NewMessageBus(), p)
	got, err := al.ProcessDirect(context.Background(), "add a meeting tomorrow at 9", "k")
	if err != nil || got != "ok" || len(p.offered) != 2 || p.offered[1] <= p.offered[0] {
		t.Fatalf("got=%q err=%v offered=%v", got, err, p.offered)
	}
}
