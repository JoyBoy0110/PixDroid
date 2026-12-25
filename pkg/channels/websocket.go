package channels

import (
	"context"
	"crypto/subtle"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"net/http"
	"os"
	"regexp"
	"strings"
	"sync"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/broadcast"
	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/dailyreview"
	"github.com/JoyBoy0110/pixdroid/pkg/i18n"
	"github.com/JoyBoy0110/pixdroid/pkg/logger"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
	"github.com/google/uuid"
	"github.com/gorilla/websocket"
)

// wsIncoming is the JSON message sent from APK to pixdroid.
type wsIncoming struct {
	Content     string   `json:"content"`
	SenderID    string   `json:"sender_id,omitempty"`
	Images      []string `json:"images,omitempty"`
	InputMode   string   `json:"input_mode,omitempty"`
	Personality string   `json:"personality,omitempty"` // optional tone/persona text chosen in the app
	Type        string   `json:"type,omitempty"`        // "tool_response" for device tool responses
	RequestID   string   `json:"request_id,omitempty"`  // correlates with tool_request
	// Conversation selects one of the app's chats. Each chat gets its own session history.
	Conversation string `json:"conversation,omitempty"`
	// Mode is the assistant mode active in the app, passed to the agent as is.
	Mode json.RawMessage `json:"mode,omitempty"`
}

// maxModeBytes bounds the mode object so a client cannot bloat every request.
const maxModeBytes = 4096

// convSep joins a connection chat ID and a conversation ID ("ws:client#conv").
const convSep = "#"

// splitChatID separates the connection part of a chat ID from the conversation part.
func splitChatID(id string) (base, conv string) {
	if i := strings.Index(id, convSep); i >= 0 {
		return id[:i], id[i+1:]
	}
	return id, ""
}

// cleanConversation keeps conversation IDs short and free of separators.
func cleanConversation(s string) string {
	var b strings.Builder
	for _, r := range s {
		if r == '-' || r == '_' || (r >= '0' && r <= '9') || (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') {
			b.WriteRune(r)
		}
		if b.Len() >= 40 {
			break
		}
	}
	return b.String()
}

// wsOutgoing is the JSON message sent from pixdroid to APK.
type wsOutgoing struct {
	Content string `json:"content"`
	Type    string `json:"type,omitempty"`
	// Conversation tells the app which chat the message belongs to (empty = unspecified).
	Conversation string `json:"conversation,omitempty"`
}

// DailyReviewConversation is the chat ID the daily brief is delivered to.
const DailyReviewConversation = "daily-review"

// WebSocketChannel is a server-side WebSocket channel that accepts
// connections from clients (e.g. a Google Assistant replacement APK).
type WebSocketChannel struct {
	writeMu sync.Mutex
	*BaseChannel
	config      config.WebSocketConfig
	configPath  string
	server      *http.Server
	upgrader    websocket.Upgrader
	clients     map[*websocket.Conn]string // conn → clientID
	chatConns   map[string]*websocket.Conn // chatID → conn
	clientTypes map[string]string          // chatID → clientType (retained after disconnect)
	mu          sync.RWMutex
	ctx         context.Context
	cancel      context.CancelFunc

	// OnStop cancels the running request of a chat (the app's Stop button).
	OnStop func(chatID string)

	// ReviewPrompt builds the daily brief prompt for the app's "Send now" button.
	ReviewPrompt func() string
}

func NewWebSocketChannel(cfg config.WebSocketConfig, msgBus *bus.MessageBus, configPath string) (*WebSocketChannel, error) {
	base := NewBaseChannel("websocket", cfg, msgBus, cfg.AllowFrom)

	return &WebSocketChannel{
		BaseChannel: base,
		config:      cfg,
		configPath:  configPath,
		upgrader: websocket.Upgrader{
			// The app sends no Origin; a web page always does, and none may talk to the agent.
			CheckOrigin: func(r *http.Request) bool { return r.Header.Get("Origin") == "" },
		},
		clients:     make(map[*websocket.Conn]string),
		chatConns:   make(map[string]*websocket.Conn),
		clientTypes: make(map[string]string),
	}, nil
}

func (c *WebSocketChannel) Start(ctx context.Context) error {
	logger.InfoC("websocket", "Starting WebSocket channel server")

	c.ctx, c.cancel = context.WithCancel(ctx)

	mux := http.NewServeMux()
	mux.HandleFunc(c.config.Path, c.handleWS)

	addr := fmt.Sprintf("%s:%d", c.config.Host, c.config.Port)
	c.server = &http.Server{
		Addr:    addr,
		Handler: mux,
	}

	c.setRunning(true)

	logger.InfoCF("websocket", "WebSocket server listening", map[string]interface{}{
		"host": c.config.Host,
		"port": c.config.Port,
		"path": c.config.Path,
	})

	go func() {
		if err := c.server.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			logger.ErrorCF("websocket", "Server error", map[string]interface{}{
				"error": err.Error(),
			})
		}
	}()

	return nil
}

func (c *WebSocketChannel) Stop(ctx context.Context) error {
	logger.InfoC("websocket", "Stopping WebSocket channel")
	c.setRunning(false)

	if c.cancel != nil {
		c.cancel()
	}

	c.mu.Lock()
	for conn, clientID := range c.clients {
		logger.DebugCF("websocket", "Closing client connection", map[string]interface{}{
			"client_id": clientID,
		})
		_ = conn.Close()
	}
	c.clients = make(map[*websocket.Conn]string)
	c.chatConns = make(map[string]*websocket.Conn)
	c.clientTypes = make(map[string]string)
	c.mu.Unlock()

	if c.server != nil {
		if err := c.server.Shutdown(ctx); err != nil {
			logger.ErrorCF("websocket", "Server shutdown error", map[string]interface{}{
				"error": err.Error(),
			})
			return err
		}
	}

	logger.InfoC("websocket", "WebSocket channel stopped")
	return nil
}

func (c *WebSocketChannel) Send(ctx context.Context, msg bus.OutboundMessage) error {
	if !c.IsRunning() {
		return fmt.Errorf("websocket channel not running")
	}

	baseID, conversation := splitChatID(msg.ChatID)
	msg.ChatID = baseID

	c.mu.RLock()
	conn, ok := c.chatConns[msg.ChatID]
	clientType := c.clientTypes[msg.ChatID] // Read under lock to avoid data race
	c.mu.RUnlock()

	if !ok {
		// Connection not found — try broadcast fallback for "main" clients.
		return c.maybeBroadcast(msg, conversation, clientType, fmt.Errorf("no connection for chat %s", msg.ChatID))
	}

	out := wsOutgoing{Content: msg.Content, Type: msg.Type, Conversation: conversation}
	data, err := json.Marshal(out)
	if err != nil {
		return fmt.Errorf("failed to marshal response: %w", err)
	}

	c.mu.RLock()
	defer c.mu.RUnlock()

	// Verify connection still exists (may have been removed during cleanup).
	if _, exists := c.clients[conn]; !exists {
		return c.maybeBroadcast(msg, conversation, c.clientTypes[msg.ChatID], fmt.Errorf("connection for chat %s no longer active", msg.ChatID))
	}

	if err := c.write(conn, data); err != nil {
		logger.ErrorCF("websocket", "Failed to send message", map[string]interface{}{
			"chat_id": msg.ChatID,
			"error":   err.Error(),
		})
		return c.maybeBroadcast(msg, conversation, c.clientTypes[msg.ChatID], err)
	}

	return nil
}

// maybeBroadcast sends a message via Android broadcast if the disconnected
// client is of type "main". Status/status_end messages are ephemeral and
// skipped. Returns the original error if broadcast is not applicable.
// clientType must be read under lock by the caller to avoid data races.
func (c *WebSocketChannel) maybeBroadcast(msg bus.OutboundMessage, conversation string, clientType string, originalErr error) error {
	// Status messages are ephemeral — don't broadcast.
	if msg.Type == "status" || msg.Type == "status_end" || msg.Type == "thought" || msg.Type == "delta" || msg.Type == "delta_end" {
		return originalErr
	}

	// Only broadcast for "main" type clients.
	if clientType != "main" {
		return originalErr
	}

	logger.InfoCF("websocket", "Using broadcast fallback for disconnected main client", map[string]interface{}{
		"chat_id":     msg.ChatID,
		"content_len": len(msg.Content),
	})

	if err := broadcast.Send(broadcast.Message{
		Content:      msg.Content,
		Type:         msg.Type,
		Conversation: conversation,
	}); err != nil {
		return fmt.Errorf("ws send failed and broadcast fallback also failed: %w", err)
	}
	return nil
}

func (c *WebSocketChannel) handleWS(w http.ResponseWriter, r *http.Request) {
	if key := c.config.APIKey; key != "" {
		if subtle.ConstantTimeCompare([]byte(r.URL.Query().Get("api_key")), []byte(key)) != 1 {
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}
	}

	conn, err := c.upgrader.Upgrade(w, r, nil)
	if err != nil {
		logger.ErrorCF("websocket", "Upgrade failed", map[string]interface{}{
			"error": err.Error(),
		})
		return
	}

	clientID := r.URL.Query().Get("client_id")
	if clientID == "" {
		clientID = uuid.New().String()
	}

	clientType := r.URL.Query().Get("client_type")
	if clientType == "" {
		clientType = "main" // Default for backward compatibility
	}

	locale := r.URL.Query().Get("locale")
	if locale == "" {
		locale = "en"
	}

	logger.InfoCF("websocket", "New WebSocket connection", map[string]interface{}{
		"client_id":   clientID,
		"client_type": clientType,
		"remote_addr": r.RemoteAddr,
	})

	chatID := fmt.Sprintf("ws:%s", clientID)

	c.mu.Lock()
	if oldConn, ok := c.chatConns[chatID]; ok {
		delete(c.clients, oldConn)
		_ = oldConn.Close()
	}
	c.clients[conn] = clientID
	c.chatConns[chatID] = conn
	c.clientTypes[chatID] = clientType
	c.mu.Unlock()

	// Send setup_required if config.json does not exist
	if c.configPath != "" {
		if _, err := os.Stat(c.configPath); os.IsNotExist(err) {
			setupMsg := wsOutgoing{
				Content: i18n.T(locale, "channel.config_required"),
				Type:    "setup_required",
			}
			if data, err := json.Marshal(setupMsg); err == nil {
				if err := c.write(conn, data); err != nil {
					logger.ErrorCF("websocket", "Failed to send setup_required", map[string]interface{}{
						"client_id": clientID,
						"error":     err.Error(),
					})
				}
			}
		}
	}

	go c.readPump(conn, clientID, chatID, clientType, locale)
}

// GetClientType returns the client type for a given chatID.
// Returns empty string if unknown. The value is retained after disconnect
// so that the broadcast fallback can check the type.
func (c *WebSocketChannel) GetClientType(chatID string) string {
	c.mu.RLock()
	defer c.mu.RUnlock()
	base, _ := splitChatID(chatID)
	return c.clientTypes[base]
}

func (c *WebSocketChannel) readPump(conn *websocket.Conn, clientID, chatID, clientType, locale string) {
	defer func() {
		c.mu.Lock()
		delete(c.clients, conn)
		if c.chatConns[chatID] == conn { // a reconnect may already own this chat
			delete(c.chatConns, chatID)
		}
		c.mu.Unlock()
		_ = conn.Close()

		logger.InfoCF("websocket", "Client disconnected", map[string]interface{}{
			"client_id": clientID,
		})
	}()

	for {
		select {
		case <-c.ctx.Done():
			return
		default:
		}

		_, message, err := conn.ReadMessage()
		if err != nil {
			if websocket.IsUnexpectedCloseError(err, websocket.CloseGoingAway, websocket.CloseNormalClosure) {
				logger.ErrorCF("websocket", "Read error", map[string]interface{}{
					"client_id": clientID,
					"error":     err.Error(),
				})
			}
			return
		}

		var incoming wsIncoming
		if err := json.Unmarshal(message, &incoming); err != nil {
			logger.ErrorCF("websocket", "Invalid JSON message", map[string]interface{}{
				"client_id": clientID,
				"error":     err.Error(),
			})
			continue
		}

		// Intercept tool_response messages: deliver to ResponseWaiter, skip inbound bus.
		if incoming.Type == "tool_response" && incoming.RequestID != "" {
			tools.DeviceResponseWaiter.Deliver(incoming.RequestID, incoming.Content)
			continue
		}

		// Stop button: cancel what is running for this chat.
		if incoming.Type == "stop" {
			stopChat := chatID
			if conv := cleanConversation(incoming.Conversation); conv != "" {
				stopChat = chatID + convSep + conv
			}
			if c.OnStop != nil {
				c.OnStop(stopChat)
			}
			continue
		}

		// Use sender_id from message if provided, otherwise use clientID.
		senderID := clientID
		if incoming.SenderID != "" {
			senderID = incoming.SenderID
		}

		content := incoming.Content
		var media []string

		// Convert base64 images directly to data URLs.
		for _, imgData := range incoming.Images {
			dataURL := "data:" + imageType(imgData) + ";base64," + imgData
			media = append(media, dataURL)
		}

		logger.DebugCF("websocket", "Received message", map[string]interface{}{
			"client_id": clientID,
			"content":   incoming.Content,
			"images":    len(incoming.Images),
		})

		inputMode := incoming.InputMode
		if inputMode == "" {
			inputMode = "text"
		}
		metadata := map[string]string{
			"input_mode":  inputMode,
			"client_type": clientType,
			"sender_name": "",
			"locale":      locale,
		}
		if incoming.Personality != "" {
			metadata["personality"] = incoming.Personality
		}
		if n := len(incoming.Mode); n > 0 && n <= maxModeBytes && incoming.Type == "" {
			metadata["assistant_mode"] = string(incoming.Mode)
		}
		targetChat := chatID
		conv := cleanConversation(incoming.Conversation)
		// Typing "show me my daily brief" in the Daily brief chat asks for the real review, not an improvised summary.
		if incoming.Type == "" && conv == DailyReviewConversation && asksForDailyBrief(content) {
			incoming.Type = "daily_review"
		}
		if incoming.Type == "daily_review" {
			// "Send now" from the app: run the review prompt inside the Daily brief chat.
			if c.ReviewPrompt == nil || !dailyreview.ReviewGate.Try(time.Now()) {
				continue
			}
			content = c.ReviewPrompt()
			conv = DailyReviewConversation
			if incoming.Personality == "" {
				delete(metadata, "personality")
			}
		}
		if conv != "" {
			targetChat = chatID + convSep + conv
		}
		c.HandleMessage(senderID, targetChat, content, media, metadata)
	}
}

// asksForDailyBrief is true for short requests like "show me my daily brief" or "daily recap".
func asksForDailyBrief(text string) bool {
	t := strings.TrimSpace(text)
	if len(t) > 80 {
		return false
	}
	return reDailyBrief.MatchString(t)
}

var reDailyBrief = regexp.MustCompile(`(?i)\bdaily\s+(brief|briefing|review|report|recap)\b|\bmy\s+(brief|briefing)\b|\bbrief\s+me\b`)

// writeWait stops a client that no longer reads from blocking every other reply.
const writeWait = 10 * time.Second

func (c *WebSocketChannel) write(conn *websocket.Conn, data []byte) error {
	c.writeMu.Lock() // gorilla allows one writer at a time
	defer c.writeMu.Unlock()
	_ = conn.SetWriteDeadline(time.Now().Add(writeWait))
	return conn.WriteMessage(websocket.TextMessage, data)
}

// imageType reads the picture's real format from its first bytes; strict providers reject a wrong label.
func imageType(b64 string) string {
	head, _ := base64.StdEncoding.DecodeString(b64[:min(len(b64), 64)/4*4])
	if t := http.DetectContentType(head); strings.HasPrefix(t, "image/") {
		return t
	}
	return "image/jpeg"
}
