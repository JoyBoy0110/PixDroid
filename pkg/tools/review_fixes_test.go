package tools

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestWebFetchGivesModelThePageAndRefusesLocal(t *testing.T) {
	s := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { _, _ = w.Write([]byte("PAGE TEXT")) }))
	defer s.Close()
	tool := NewWebFetchTool(0)
	args := map[string]interface{}{"url": s.URL}
	if r := tool.Execute(context.Background(), args); !r.IsError {
		t.Fatal("loopback address was fetched")
	}
	tool.allowLocal = true
	if r := tool.Execute(context.Background(), args); !strings.Contains(r.ForLLM, "PAGE TEXT") {
		t.Fatalf("model did not get the page: %s", r.ForLLM)
	}
}

func TestIntentCannotBypassCommunicationSwitch(t *testing.T) {
	cfg := config.DefaultAndroidToolsConfig() // Communication is off by default
	tool := NewAndroidTool(cfg)
	tool.SetSendCallback(func(_, _, _, _ string) error { t.Fatal("request was sent to the phone"); return nil })
	ctx := withChat(context.Background(), "websocket", "ws:a")
	for _, args := range []map[string]interface{}{
		{"action": "intent", "intent_action": "android.intent.action.CALL", "intent_data": "tel:123"},
		{"action": "intent", "intent_action": "android.intent.action.VIEW", "intent_data": " SMSTO:123"},
	} {
		if r := tool.Execute(ctx, args); !r.IsError || !strings.Contains(r.ForLLM, "switched off") {
			t.Fatalf("%v was not refused: %s", args, r.ForLLM)
		}
	}
}

func TestToolUsesTheRequestsChat(t *testing.T) {
	msg := NewMessageTool()
	var got string
	msg.SetSendCallback(func(_, chatID, _ string) error { got = chatID; return nil })
	msg.SetContext("websocket", "ws:other") // another chat set the shared default
	reg := NewToolRegistry()
	reg.Register(msg)
	reg.ExecuteWithContext(context.Background(), "message", map[string]interface{}{"content": "hi"}, "websocket", "ws:mine", nil)
	if got != "ws:mine" {
		t.Fatalf("sent to %q", got)
	}
}
