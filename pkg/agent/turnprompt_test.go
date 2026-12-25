package agent

import (
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

func TestTooLargeShrinksOnlyTheOutgoingRequest(t *testing.T) {
	long := strings.Repeat("x", 10000)
	msgs := []providers.Message{{Role: "system", Content: "s"}, {Role: "user", Content: "old"}, {Role: "assistant", Content: "a"},
		{Role: "user", Content: "new"}, {Role: "tool", Content: long}}
	if !tooLarge("413 request too large: tokens per minute") {
		t.Fatal("413 not recognised")
	}
	out := shrinkOutgoing(msgs)
	if len(out) != 3 || out[1].Content != "new" || len(out[2].Content) >= len(long) || msgs[4].Content != long {
		t.Fatalf("shrink = %d messages, original tool len %d", len(out), len(msgs[4].Content))
	}
}

func TestOldToolResultsAreShortened(t *testing.T) {
	long := strings.Repeat("x", 5000)
	h := []providers.Message{{Role: "user", Content: "a"}, {Role: "tool", Content: long}, {Role: "user", Content: "b"}, {Role: "tool", Content: long}}
	out := trimOldToolResults(h, true)
	if len(out[1].Content) > 1000 || out[3].Content != long || h[1].Content != long {
		t.Fatalf("old=%d current=%d", len(out[1].Content), len(out[3].Content))
	}
}

func TestClockGoesInFrontOfTheLastUserMessage(t *testing.T) {
	msgs := []providers.Message{{Role: "system", Content: "s"}, {Role: "user", Content: "hi"}}
	out := withClock(msgs, time.Now())
	if !strings.HasPrefix(out[1].Content, "[Current time:") || !strings.HasSuffix(out[1].Content, "hi") || msgs[1].Content != "hi" {
		t.Fatalf("got %q", out[1].Content)
	}
}
