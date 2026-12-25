package agent

import (
	"context"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
)

func TestHeartbeatAnswersAreSentOnlyWhenTheySaySomething(t *testing.T) {
	for _, quiet := range []string{"", "HEARTBEAT_OK", "All good. HEARTBEAT_OK", SilentReplyToken, noResponseText} {
		if HeartbeatWorthSending(quiet) {
			t.Errorf("%q would be sent", quiet)
		}
	}
	if !HeartbeatWorthSending("Your train leaves in 20 minutes.") {
		t.Error("a real answer was dropped")
	}
}

func TestSubagentResultReachesTheChat(t *testing.T) {
	mb := bus.NewMessageBus()
	al := &AgentLoop{bus: mb}
	_, err := al.processSystemMessage(context.Background(), bus.InboundMessage{Channel: "system", SenderID: "subagent:1", ChatID: "websocket:c1", Content: "Task 'x' completed.\n\nResult:\nfound it"})
	if err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()
	m, ok := mb.SubscribeOutbound(ctx)
	if !ok || m.ChatID != "c1" || m.Content != "found it" {
		t.Fatalf("got %+v", m)
	}
}
