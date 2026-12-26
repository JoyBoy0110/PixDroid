package agent

import (
	"context"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
	"github.com/stretchr/testify/assert"
)

func TestAssistantModeAddsRulesAndBlocksTools(t *testing.T) {
	ctx := withAssistantMode(context.Background(), map[string]string{
		"assistant_mode": `{"name":"Driving","screen_free":true,"tone":"Calm.","off":["media","web"],"length":"shorter"}`,
	})
	messages := []providers.Message{{Role: "system", Content: "base\n\n## Current Time\nnow"}}
	applyAssistantMode(ctx, messages)

	sys := messages[0].Content
	assert.Contains(t, sys, "## Assistant mode: Driving")
	assert.Contains(t, sys, "cannot look at the screen")
	assert.Contains(t, sys, "Calm.")
	assert.Less(t, len("base"), len(sys))
	assert.Regexp(t, `(?s)Assistant mode.*## Current Time`, sys)

	blocked := tools.BlockedFrom(ctx)
	assert.True(t, blocked.Refuses("web_search", nil))
	assert.True(t, blocked.Refuses("android", map[string]interface{}{"action": "media_play_pause"}))
	assert.False(t, blocked.Refuses("android", map[string]interface{}{"action": "set_alarm"}))

	registry := tools.NewToolRegistry()
	registry.Register(tools.NewWebFetchTool(100))
	res := registry.ExecuteWithContext(ctx, "web_fetch", nil, "", "", nil)
	assert.True(t, res.IsError)
	assert.Contains(t, res.ForLLM, "switched off")
}

func TestNoAssistantModeChangesNothing(t *testing.T) {
	for _, raw := range []string{"", "not json", `{"off":["web"]}`} {
		ctx := withAssistantMode(context.Background(), map[string]string{"assistant_mode": raw})
		messages := []providers.Message{{Role: "system", Content: "base"}}
		applyAssistantMode(ctx, messages)
		assert.Equal(t, "base", messages[0].Content, raw)
		assert.Nil(t, tools.BlockedFrom(ctx), raw)
	}
}

func TestWhichModeAnsweredWithoutLLM(t *testing.T) {
	on := map[string]string{"assistant_mode": `{"name":"Workout"}`}
	reply, ok := modeReply("en", on, "in what mode are you")
	assert.True(t, ok)
	assert.Contains(t, reply, "Workout")

	for _, why := range []string{"off", "no_auto", "no_match"} {
		reply, ok = modeReply("en", map[string]string{"assistant_mode": `{"name":"","why":"` + why + `"}`}, "What mode are you in?")
		assert.True(t, ok, why)
		assert.Contains(t, reply, "No assistant mode is on", why)
	}

	for _, text := range []string{"what mode is my phone on", "set the ringer to silent mode"} {
		_, ok = modeReply("en", on, text)
		assert.False(t, ok, text)
	}
	reply, ok = modeReply("en", map[string]string{}, "in what mode are you")
	assert.True(t, ok, "with no details the model would make a mode up")
	assert.Equal(t, "No assistant mode is on.", reply)
}
