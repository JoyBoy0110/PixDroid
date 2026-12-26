package agent

import (
	"context"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func TestSilentTokenBecomesAReplyInTheApp(t *testing.T) {
	cfg := &config.Config{Agents: config.AgentsConfig{Defaults: config.AgentDefaults{Workspace: t.TempDir(), DataDir: t.TempDir(), MaxTokens: 4096, MaxToolIterations: 3}}}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), &simpleMockProvider{response: SilentReplyToken})
	ask := func(channel string) string {
		reply, err := al.processMessage(context.Background(), bus.InboundMessage{Channel: channel, ChatID: "c", SenderID: "u", SessionKey: channel + ":c", Content: "do the odd thing"})
		require.NoError(t, err)
		return reply
	}
	assert.Equal(t, "Sorry, I can't reply to that.", ask("websocket"))
	assert.Empty(t, ask("telegram"))

	called := []providers.Message{{Role: "user"}, {Role: "assistant", ToolCalls: []providers.ToolCall{{Function: &providers.FunctionCall{Name: "message"}}}}, {Role: "tool"}}
	assert.True(t, answeredByTool(called))
	assert.False(t, answeredByTool(append(called, providers.Message{Role: "user"})))
}
