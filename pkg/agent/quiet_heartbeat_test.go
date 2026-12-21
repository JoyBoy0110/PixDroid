package agent

import (
	"context"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
)

// The periodic heartbeat check runs against the user's live chat. It must not leave status lines, thought steps
// or streamed text there: "HEARTBEAT_OK" bubbles used to pile up in the feed while nobody was typing.
func TestQuietHeartbeatSendsNothingToTheChat(t *testing.T) {
	mb := bus.NewMessageBus()
	al := &AgentLoop{bus: mb}
	quiet := processOptions{Channel: "websocket", ChatID: "c", Quiet: true, SessionKey: "heartbeat"}
	al.thought(quiet, "Reading your request")
	if quiet.showsProgress() {
		t.Fatal("a quiet run must not show progress")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 100*time.Millisecond)
	defer cancel()
	if m, ok := mb.SubscribeOutbound(ctx); ok {
		t.Fatalf("a quiet run published %+v", m)
	}

	loud := processOptions{Channel: "websocket", ChatID: "c"}
	al.thought(loud, "Reading your request")
	ctx2, cancel2 := context.WithTimeout(context.Background(), time.Second)
	defer cancel2()
	if m, ok := mb.SubscribeOutbound(ctx2); !ok || m.Type != "thought" {
		t.Fatalf("a normal run must still show its steps, got %+v %v", m, ok)
	}
}
