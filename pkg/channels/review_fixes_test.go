package channels

import (
	"net/http"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestChatSocketUsesGatewayKeyAndRefusesWebPages(t *testing.T) {
	cfg := config.DefaultConfig()
	cfg.Gateway.APIKey = "k1"
	m, err := NewManager(cfg, bus.NewMessageBus(), "")
	if err != nil {
		t.Fatal(err)
	}
	ws, ok := m.channels["websocket"].(*WebSocketChannel)
	if !ok || ws.config.APIKey != "k1" {
		t.Fatal("websocket did not take the gateway key")
	}
	if ws.upgrader.CheckOrigin(&http.Request{Header: http.Header{"Origin": {"https://evil.example"}}}) {
		t.Fatal("a web page was accepted")
	}
}
