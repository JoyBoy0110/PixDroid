package agent

import (
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"strings"
	"testing"
)

func TestStripHeartbeatToken(t *testing.T) {
	cases := map[string]string{
		"HEARTBEAT_OK":                  "",
		"`HEARTBEAT_OK`":                "",
		"Done. HEARTBEAT_OK":            "Done.",
		"Your day looks free.":          "Your day looks free.",
		"HEARTBEAT_OK\nI set the alarm": "I set the alarm",
	}
	for in, want := range cases {
		if got := StripHeartbeatToken(in); got != want {
			t.Errorf("%q -> %q, want %q", in, got, want)
		}
	}
}

func TestChatSystemPromptDoesNotMentionTheHeartbeatToken(t *testing.T) {
	cb := NewContextBuilder(t.TempDir(), t.TempDir())
	if strings.Contains(cb.BuildSystemPrompt(), "HEARTBEAT_OK") {
		t.Fatal("normal chats must not be told about HEARTBEAT_OK, or models blurt it out")
	}
}

func TestOldHeartbeatRepliesAreNeverShownToTheModelAgain(t *testing.T) {
	in := []providers.Message{
		{Role: "user", Content: "hi"},
		{Role: "assistant", Content: "HEARTBEAT_OKHEARTBEAT_OK"},
		{Role: "user", Content: "what is on today"},
		{Role: "assistant", Content: "Nothing. HEARTBEAT_OK"},
	}
	out := dropHeartbeatNoise(in)
	if len(out) != 3 || out[2].Content != "Nothing." {
		t.Fatalf("got %+v", out)
	}
	for _, m := range out {
		if strings.Contains(m.Content, "HEARTBEAT_OK") {
			t.Fatalf("token left in %+v", m)
		}
	}
}
