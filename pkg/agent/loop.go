// PixDroid - Ultra-lightweight personal AI agent
// Inspired by and based on nanobot: https://github.com/HKUDS/nanobot
// License: MIT
//
// Copyright (c) 2026 PixDroid contributors

package agent

import (
	"context"
	"encoding/json"
	"fmt"
	"github.com/JoyBoy0110/pixdroid/pkg/debuglog"
	"os"
	"path/filepath"
	"runtime/debug"
	"strings"
	"sync"
	"sync/atomic"
	"time"
	"unicode/utf8"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/channels"
	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/constants"
	"github.com/JoyBoy0110/pixdroid/pkg/i18n"
	"github.com/JoyBoy0110/pixdroid/pkg/logger"
	"github.com/JoyBoy0110/pixdroid/pkg/mcp"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/session"
	"github.com/JoyBoy0110/pixdroid/pkg/state"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
	"github.com/JoyBoy0110/pixdroid/pkg/utils"
)

type AgentLoop struct {
	cfg         *config.Config
	bus         *bus.MessageBus
	provider    providers.LLMProvider
	workspace   string
	model       string
	visionModel string
	fastActions bool
	// RoutineResolver turns a message that is exactly a saved routine trigger into its prompt.
	RoutineResolver func(text string) (string, bool)
	maxTokens       int     // Maximum tokens for API response
	temperature     float64 // Temperature for LLM (0 = not sent)
	contextWindow   int     // Maximum context window size in tokens (for summarization)
	maxIterations   int
	sessions        *session.SessionManager
	state           *state.Manager
	contextBuilder  *ContextBuilder
	tools           *tools.ToolRegistry
	userStore       *UserStore
	running         atomic.Bool
	migrationOnce   sync.Once
	summarizing     sync.Map // Tracks which sessions are currently being summarized
	channelManager  *channels.Manager
	rateLimiter     *rateLimiter
	mcpManager      *mcp.Manager
	activeProcs     map[string]*activeProcess
	procsMu         sync.Mutex
	mediaDir        string
	queueMessages   bool
	showErrors      bool
	showWarnings    bool
}

type activeProcess struct {
	cancel context.CancelFunc
	done   chan struct{}
}

// processOptions configures how a message is processed
type processOptions struct {
	SessionKey      string            // Session identifier for history/context
	Channel         string            // Target channel for tool execution
	ChatID          string            // Target chat ID for tool execution
	UserMessage     string            // User message content (may include prefix)
	Media           []string          // Base64 data URLs for images
	DefaultResponse string            // Response when LLM returns empty
	EnableSummary   bool              // Whether to trigger summarization
	SendResponse    bool              // Whether to send response via bus
	NoHistory       bool              // If true, don't load session history (for heartbeat)
	Quiet           bool              // If true, send nothing to the chat while working (status, thoughts, streamed text)
	MustReply       bool              // If true, a NO_REPLY answer becomes a short "can't reply" message
	InputMode       string            // "voice" or "text"
	Metadata        map[string]string // Channel metadata (e.g. client_type)
	ResolvedUser    *User             // Resolved user from user directory (nil if unknown)
	Locale          string            // Normalized locale code (e.g. "en", "ja")
}

// createToolRegistry creates a tool registry with common tools.
// This is shared between main agent and subagents.
func createToolRegistry(workspace string, restrict bool, cfg *config.Config, msgBus *bus.MessageBus, dataDir string) *tools.ToolRegistry {
	registry := tools.NewToolRegistry()

	// File system tools
	registry.Register(tools.NewReadFileTool(workspace, restrict))
	registry.Register(tools.NewWriteFileTool(workspace, restrict))
	registry.Register(tools.NewListDirTool(workspace, restrict))
	registry.Register(tools.NewEditFileTool(workspace, restrict))
	registry.Register(tools.NewAppendFileTool(workspace, restrict))

	// Copy file tool (allows copying from media dir to workspace)
	mediaDir := filepath.Join(dataDir, "media")
	registry.Register(tools.NewCopyFileTool(workspace, mediaDir, restrict))

	// Shell execution (disabled by default for security)
	if cfg.Tools.Exec.Enabled {
		registry.Register(tools.NewExecTool(workspace, restrict))
	}

	if searchTool := tools.NewWebSearchTool(tools.WebSearchToolOptions{
		BraveAPIKey:          cfg.Tools.Web.Brave.APIKey,
		BraveMaxResults:      cfg.Tools.Web.Brave.MaxResults,
		BraveEnabled:         cfg.Tools.Web.Brave.Enabled,
		DuckDuckGoMaxResults: cfg.Tools.Web.DuckDuckGo.MaxResults,
		DuckDuckGoEnabled:    cfg.Tools.Web.DuckDuckGo.Enabled,
	}); searchTool != nil {
		registry.Register(searchTool)
	}
	registry.Register(tools.NewWebFetchTool(12000))
	registry.Register(tools.NewWeatherTool())
	registry.Register(tools.NewEmailTool(cfg))
	registry.Register(tools.NewReadEmailTool(cfg))
	registry.Register(tools.NewOpenAttachmentTool(cfg))
	registry.Register(tools.NewDriveTool(cfg))

	// Android device control tool
	sendCallbackWithType := func(channel, chatID, content, msgType string) error {
		msgBus.PublishOutbound(bus.OutboundMessage{
			Channel: channel,
			ChatID:  chatID,
			Content: content,
			Type:    msgType,
		})
		return nil
	}
	if cfg.Tools.Android.Enabled {
		androidTool := tools.NewAndroidTool(cfg.Tools.Android)
		androidTool.SetSendCallback(sendCallbackWithType)
		registry.Register(androidTool)
	}
	registry.Register(tools.NewPackagesTool(cfg, dataDir, registry))

	// Message tool - available to both agent and subagent
	// Subagent uses it to communicate directly with user
	messageTool := tools.NewMessageTool()
	messageTool.SetSendCallback(func(channel, chatID, content string) error {
		msgBus.PublishOutbound(bus.OutboundMessage{
			Channel: channel,
			ChatID:  chatID,
			Content: content,
		})
		return nil
	})
	// StateResolver is injected later in NewAgentLoop after stateManager is created
	registry.Register(messageTool)

	return registry
}

func NewAgentLoop(cfg *config.Config, msgBus *bus.MessageBus, provider providers.LLMProvider) *AgentLoop {
	workspace := cfg.WorkspacePath()
	dataDir := cfg.DataPath()
	_ = os.MkdirAll(workspace, 0755)
	_ = os.MkdirAll(dataDir, 0755)

	restrict := cfg.Agents.Defaults.RestrictToWorkspace

	// Create media directory for persisting images
	mediaDir := filepath.Join(dataDir, "media")
	_ = os.MkdirAll(mediaDir, 0755)

	// Create tool registry for main agent
	toolsRegistry := createToolRegistry(workspace, restrict, cfg, msgBus, dataDir)

	// Create subagent manager with its own tool registry
	subagentManager := tools.NewSubagentManager(provider, cfg.LLM.Model, workspace, msgBus)
	subagentTools := createToolRegistry(workspace, restrict, cfg, msgBus, dataDir)
	// Subagent doesn't need spawn/subagent tools to avoid recursion
	subagentManager.SetTools(subagentTools)

	// Register spawn tool (for main agent only)
	spawnTool := tools.NewSpawnTool(subagentManager)
	toolsRegistry.Register(spawnTool)

	// Register exit tool (for main agent only, voice/assistant mode)
	exitTool := tools.NewExitTool()
	exitTool.SetSendCallback(func(channel, chatID, content, msgType string) error {
		msgBus.PublishOutbound(bus.OutboundMessage{
			Channel: channel,
			ChatID:  chatID,
			Content: content,
			Type:    msgType,
		})
		return nil
	})
	toolsRegistry.Register(exitTool)

	// Register subagent tool (synchronous execution)
	subagentTool := tools.NewSubagentTool(subagentManager)
	toolsRegistry.Register(subagentTool)

	// Use dataDir for sessions and state (outside workspace for security)
	sessionsManager := session.NewSessionManager(filepath.Join(dataDir, "sessions"))

	// Create state manager for atomic state persistence
	stateManager := state.NewManager(dataDir)

	// Inject state resolver into message tools for cross-channel "app" alias
	if tool, ok := toolsRegistry.Get("message"); ok {
		if mt, ok := tool.(*tools.MessageTool); ok {
			mt.SetStateResolver(stateManager)
		}
	}
	if tool, ok := subagentTools.Get("message"); ok {
		if mt, ok := tool.(*tools.MessageTool); ok {
			mt.SetStateResolver(stateManager)
		}
	}

	// Create user store
	userStore := NewUserStore(dataDir)

	// Create context builder and set tools registry
	contextBuilder := NewContextBuilder(workspace, dataDir)
	contextBuilder.SetToolsRegistry(toolsRegistry)
	contextBuilder.SetUserStore(userStore)
	contextBuilder.SetUserName(func() string { return cfg.UserName })

	// Register user tool
	userTool := tools.NewUserTool(userStore.AsDirectory(), userStore.NeedsMigration())
	toolsRegistry.Register(userTool)
	subagentTools.Register(userTool)

	// Register memory tool (conditionally based on config)
	contextBuilder.SetMemoryToolEnabled(cfg.Tools.Memory.Enabled)
	if cfg.Tools.Memory.Enabled {
		memoryTool := tools.NewMemoryTool(contextBuilder.GetMemory())
		toolsRegistry.Register(memoryTool)
		subagentTools.Register(memoryTool)
	}

	skillTool := tools.NewSkillTool(contextBuilder.GetSkillsLoader())
	toolsRegistry.Register(skillTool)
	subagentTools.Register(skillTool)

	// MCP server manager and bridge tool
	var mcpManager *mcp.Manager
	if len(cfg.Tools.MCP) > 0 {
		mcpManager = mcp.NewManager(cfg.Tools.MCP)
		mcpBridgeTool := tools.NewMCPBridgeTool(mcpManager)
		toolsRegistry.Register(mcpBridgeTool)
		subagentTools.Register(mcpBridgeTool)
		contextBuilder.SetMCPManager(mcpManager)
	}

	return &AgentLoop{
		cfg:            cfg,
		bus:            msgBus,
		provider:       provider,
		workspace:      workspace,
		model:          cfg.LLM.Model,
		visionModel:    cfg.LLM.VisionModel,
		fastActions:    cfg.FastActions,
		maxTokens:      cfg.Agents.Defaults.MaxTokens,
		temperature:    cfg.Agents.Defaults.Temperature,
		contextWindow:  cfg.Agents.Defaults.ContextWindow,
		maxIterations:  cfg.Agents.Defaults.MaxToolIterations,
		sessions:       sessionsManager,
		state:          stateManager,
		contextBuilder: contextBuilder,
		tools:          toolsRegistry,
		userStore:      userStore,
		summarizing:    sync.Map{},
		rateLimiter:    newRateLimiter(cfg.RateLimits.MaxToolCallsPerMinute, cfg.RateLimits.MaxRequestsPerMinute),
		mcpManager:     mcpManager,
		activeProcs:    make(map[string]*activeProcess),
		mediaDir:       mediaDir,
		queueMessages:  cfg.Agents.Defaults.QueueMessages,
		showErrors:     cfg.Agents.Defaults.ShowErrors,
		showWarnings:   cfg.Agents.Defaults.ShowWarnings,
	}
}

func (al *AgentLoop) Run(ctx context.Context) error {
	al.running.Store(true)

	for al.running.Load() {
		select {
		case <-ctx.Done():
			return nil
		default:
			msg, ok := al.bus.ConsumeInbound(ctx)
			if !ok {
				continue
			}

			sessionKey := msg.SessionKey
			if sessionKey == "" {
				sessionKey = fmt.Sprintf("%s:%s", msg.Channel, msg.ChatID)
			}

			al.procsMu.Lock()
			if active, exists := al.activeProcs[sessionKey]; exists {
				if al.queueMessages {
					// Queue mode: wait for completion
					al.procsMu.Unlock()
					select {
					case <-active.done:
					case <-ctx.Done():
						return nil
					}
					al.procsMu.Lock()
				} else {
					// Cancel mode: cancel and replace
					active.cancel()
					al.procsMu.Unlock()
					select {
					case <-active.done:
					case <-time.After(5 * time.Second):
						logger.WarnCF("agent", "Timed out waiting for cancelled process",
							map[string]interface{}{"session_key": sessionKey})
					}
					al.procsMu.Lock()
				}
			}

			procCtx, procCancel := context.WithCancel(ctx)
			done := make(chan struct{})
			al.activeProcs[sessionKey] = &activeProcess{cancel: procCancel, done: done}
			al.procsMu.Unlock()

			go func(m bus.InboundMessage, sk string) {
				defer func() {
					// Clear status indicator on completion (normal, error, or cancel)
					if !constants.IsInternalChannel(m.Channel) {
						al.bus.PublishOutbound(bus.OutboundMessage{
							Channel: m.Channel, ChatID: m.ChatID,
							Type: "status_end",
						})
					}
					close(done)
					al.procsMu.Lock()
					if cur, ok := al.activeProcs[sk]; ok && cur.done == done {
						delete(al.activeProcs, sk)
					}
					al.procsMu.Unlock()
					procCancel()
				}()

				// One panic must not take the whole backend down.
				response, err := func() (reply string, err error) {
					defer func() {
						if r := recover(); r != nil {
							logger.ErrorCF("agent", "Turn crashed", map[string]interface{}{"panic": fmt.Sprint(r), "stack": string(debug.Stack())})
							err = fmt.Errorf("internal error: %v", r)
						}
					}()
					return al.processMessage(procCtx, m)
				}()

				if procCtx.Err() != nil {
					return
				}
				if err != nil {
					if al.showErrors {
						al.bus.PublishOutbound(bus.OutboundMessage{
							Channel: m.Channel, ChatID: m.ChatID,
							Content: shortLLMError(errLocale(m), err), Type: "error",
						})
					}
					return
				}
				if response != "" {
					al.bus.PublishOutbound(bus.OutboundMessage{
						Channel: m.Channel, ChatID: m.ChatID, Content: response,
					})
				}
			}(msg, sessionKey)
		}
	}

	return nil
}

// StopChat cancels the request running for a chat (the app's Stop button) and tells the
// user it stopped. It reports whether something was running.
func (al *AgentLoop) StopChat(channel, chatID string) bool {
	sessionKey := fmt.Sprintf("%s:%s", channel, chatID)
	al.procsMu.Lock()
	active, ok := al.activeProcs[sessionKey]
	al.procsMu.Unlock()
	debuglog.Default.Addf("stop", "session=%s running=%v", sessionKey, ok)
	if !ok {
		return false
	}
	active.cancel()
	al.bus.PublishOutbound(bus.OutboundMessage{Channel: channel, ChatID: chatID, Content: "⏹ Stopped."})
	return true
}

func (al *AgentLoop) Stop() {
	al.running.Store(false)
	if al.mcpManager != nil {
		al.mcpManager.Stop()
	}
}

func (al *AgentLoop) RegisterTool(tool tools.Tool) {
	al.tools.Register(tool)
}

func (al *AgentLoop) SetChannelManager(cm *channels.Manager) {
	al.channelManager = cm

	// Propagate enabled channels to context builder and message tools
	if cm != nil {
		channels := cm.GetEnabledChannels()
		al.contextBuilder.SetEnabledChannels(channels)
		if tool, ok := al.tools.Get("message"); ok {
			if mt, ok := tool.(*tools.MessageTool); ok {
				mt.SetEnabledChannels(channels)
			}
		}
	}
}

// StateManager returns the state manager used by this agent loop.
// This allows sharing the same instance with other services (e.g. heartbeat).
func (al *AgentLoop) StateManager() *state.Manager {
	return al.state
}

// RecordLastChannel records the last active channel for this workspace.
// This uses the atomic state save mechanism to prevent data loss on crash.
func (al *AgentLoop) RecordLastChannel(channel string) error {
	return al.state.SetLastChannel(channel)
}

// RecordLastChatID records the last active chat ID for this workspace.
// This uses the atomic state save mechanism to prevent data loss on crash.
func (al *AgentLoop) RecordLastChatID(chatID string) error {
	return al.state.SetLastChatID(chatID)
}

func (al *AgentLoop) ProcessDirect(ctx context.Context, content, sessionKey string) (string, error) {
	return al.ProcessDirectWithChannel(ctx, content, sessionKey, "cli", "direct")
}

func (al *AgentLoop) ProcessDirectWithChannel(ctx context.Context, content, sessionKey, channel, chatID string) (string, error) {
	msg := bus.InboundMessage{
		Channel:    channel,
		SenderID:   "cron",
		ChatID:     chatID,
		Content:    content,
		SessionKey: sessionKey,
	}

	return al.processMessage(ctx, msg)
}

// ProcessHeartbeat processes a heartbeat request without session history.
// Each heartbeat is independent and doesn't accumulate context.
// LastMainChannel returns the channel and chat ID of the most recent app ("main") session,
// or empty strings when none exists or it is internal.
func (al *AgentLoop) LastMainChannel() (string, string) {
	last := al.state.GetLastMainChannel()
	if last == "" {
		last = al.state.GetLastChannel()
	}
	parts := strings.SplitN(last, ":", 2)
	if len(parts) != 2 || parts[0] == "" || parts[1] == "" || constants.IsInternalChannel(parts[0]) {
		return "", ""
	}
	return parts[0], parts[1]
}

// ProcessQuietHeartbeat runs the periodic "anything needs attention?" check. It reaches the model like any other
// request but shows nothing in the chat while it works: no status, no thought steps and no streamed text. Only the
// returned text is for the caller, which decides whether anything is worth telling the user.
func (al *AgentLoop) ProcessQuietHeartbeat(ctx context.Context, content, channel, chatID string) (string, error) {
	// The check never reads its history, so only the last few runs are kept.
	if al.sessions != nil {
		al.sessions.TruncateHistory("heartbeat", 20)
	}
	return al.runAgentLoop(ctx, processOptions{
		SessionKey:      "heartbeat",
		Channel:         channel,
		ChatID:          chatID,
		UserMessage:     content,
		DefaultResponse: noResponseText,
		NoHistory:       true,
		Quiet:           true,
	})
}

// HeartbeatWorthSending reports whether a heartbeat answer says something the user should see.
func HeartbeatWorthSending(response string) bool {
	r := strings.TrimSpace(response)
	return r != "" && r != noResponseText && !strings.Contains(r, "HEARTBEAT_OK") && !strings.Contains(r, SilentReplyToken)
}

// answeredByTool reports whether this turn already spoke to the user (message) or closed the assistant (exit).
func answeredByTool(history []providers.Message) bool {
	for i := len(history) - 1; i >= 0 && history[i].Role != "user"; i-- {
		for _, tc := range history[i].ToolCalls {
			if tc.Function != nil && (tc.Function.Name == "message" || tc.Function.Name == "exit") {
				return true
			}
		}
	}
	return false
}

// noResponseText is the placeholder for a turn that produced no words.
const noResponseText = "I've completed processing but have no response to give."

// showsProgress says whether status lines, thought steps and streamed text go to the chat for this run.
func (o processOptions) showsProgress() bool {
	return !o.Quiet && !constants.IsInternalChannel(o.Channel)
}

func (al *AgentLoop) ProcessHeartbeat(ctx context.Context, content, channel, chatID string) (string, error) {
	return al.runAgentLoop(ctx, processOptions{
		SessionKey:      "heartbeat",
		Channel:         channel,
		ChatID:          chatID,
		UserMessage:     content,
		DefaultResponse: "I've completed processing but have no response to give.",
		EnableSummary:   false,
		SendResponse:    false,
		NoHistory:       true, // Don't load session history for heartbeat
	})
}

func (al *AgentLoop) processMessage(ctx context.Context, msg bus.InboundMessage) (string, error) {
	// Add message preview to log (show full content for error messages)
	var logContent string
	if strings.Contains(msg.Content, "Error:") || strings.Contains(msg.Content, "error") {
		logContent = msg.Content // Full content for errors
	} else {
		logContent = utils.Truncate(msg.Content, 80)
	}
	logger.InfoCF("agent", fmt.Sprintf("Processing message from %s:%s: %s", msg.Channel, msg.SenderID, logContent),
		map[string]interface{}{
			"channel":     msg.Channel,
			"chat_id":     msg.ChatID,
			"sender_id":   msg.SenderID,
			"session_key": msg.SessionKey,
		})

	// Route system messages to processSystemMessage
	if msg.Channel == "system" {
		return al.processSystemMessage(ctx, msg)
	}

	// Extract input_mode and locale from metadata
	inputMode := "text"
	locale := "en"
	if msg.Metadata != nil {
		if mode, ok := msg.Metadata["input_mode"]; ok && mode != "" {
			inputMode = mode
		}
		if l, ok := msg.Metadata["locale"]; ok && l != "" {
			locale = i18n.NormalizeLocale(l)
		}
	}

	ctx = withAssistantMode(ctx, msg.Metadata)

	// Check request rate limit
	if err := al.rateLimiter.checkRequest(); err != nil {
		logger.WarnCF("agent", "Request rate limited",
			map[string]interface{}{
				"channel":   msg.Channel,
				"sender_id": msg.SenderID,
			})
		return i18n.Tf(locale, "agent.rate_limited", err), nil
	}

	// Check for commands
	if response, handled := al.handleCommand(ctx, msg, locale); handled {
		return response, nil
	}

	// "Which model are you?" / "switch model": answered here, with no LLM call and no tokens.
	if mc, ok := al.provider.(modelController); ok {
		if reply, handled := modelReply(mc, msg.Content); handled {
			debuglog.Default.Addf("model", "answered without the LLM: %q", utils.Truncate(msg.Content, 40))
			return reply, nil
		}
	}

	if reply, handled := modeReply(locale, msg.Metadata, msg.Content); handled {
		al.recordFast(msg, reply)
		return reply, nil
	}

	// "Where is the setting for X": the app knows its own screens, no model needed.
	if msg.Channel == "websocket" {
		if reply, ok := settingReply(msg.Content); ok {
			al.recordFast(msg, reply)
			return reply, nil
		}
	}

	// Send migration notice once on first message
	al.migrationOnce.Do(func() {
		if al.userStore != nil && al.userStore.NeedsMigration() {
			al.bus.PublishOutbound(bus.OutboundMessage{
				Channel: msg.Channel,
				ChatID:  msg.ChatID,
				Content: i18n.T(locale, "agent.migration_notice"),
			})
		}
	})

	// Resolve sender name from user directory
	userMessage := msg.Content
	var resolvedUser *User
	if al.userStore != nil {
		resolvedUser = al.userStore.ResolveByChannelID(msg.Channel, msg.SenderID)
		if resolvedUser != nil {
			userMessage = fmt.Sprintf("[%s]: %s", resolvedUser.Name, msg.Content)
		} else if msg.Channel != "websocket" {
			// Unknown user: prefix with channel:senderID
			userMessage = fmt.Sprintf("[%s:%s]: %s", msg.Channel, msg.SenderID, msg.Content)
		}
		// WebSocket with no linked user: no prefix
	}

	if al.RoutineResolver != nil {
		if prompt, ok := al.RoutineResolver(msg.Content); ok {
			debuglog.Default.Addf("routine", "triggered by %q", msg.Content)
			userMessage = prompt
		}
	}

	// Simple commands never need a model: answer them instantly.
	if msg.Channel == "websocket" && len(msg.Media) == 0 && userMessage == msg.Content {
		if reply, ok := al.fastLane(ctx, msg); ok {
			al.recordFast(msg, reply)
			return reply, nil
		}
	}

	// Process as user message
	reply, err := al.runAgentLoop(ctx, processOptions{
		SessionKey:      msg.SessionKey,
		Channel:         msg.Channel,
		ChatID:          msg.ChatID,
		UserMessage:     userMessage,
		Media:           msg.Media,
		DefaultResponse: "I've completed processing but have no response to give.",
		EnableSummary:   true,
		SendResponse:    false,
		InputMode:       inputMode,
		Metadata:        msg.Metadata,
		ResolvedUser:    resolvedUser,
		Locale:          locale,
		MustReply:       msg.Channel == "websocket",
	})
	// Fail-safe: when no model could answer (no tokens, no internet), simple commands still work offline.
	if isModelFailure(err) {
		if offline, ok := al.offlineFallback(ctx, msg, msg.Content); ok {
			return offline, nil
		}
	}
	return reply, err
}

// recordFast keeps a fast-lane exchange in the session so follow-ups ("cancel that") have context.
func (al *AgentLoop) recordFast(msg bus.InboundMessage, reply string) {
	if al.sessions == nil || msg.SessionKey == "" {
		return
	}
	al.sessions.AddMessage(msg.SessionKey, "user", msg.Content)
	al.sessions.AddMessage(msg.SessionKey, "assistant", reply)
	_ = al.sessions.Save(msg.SessionKey)
}

func (al *AgentLoop) processSystemMessage(ctx context.Context, msg bus.InboundMessage) (string, error) {
	// Verify this is a system message
	if msg.Channel != "system" {
		return "", fmt.Errorf("processSystemMessage called with non-system message channel: %s", msg.Channel)
	}

	logger.InfoCF("agent", "Processing system message",
		map[string]interface{}{
			"sender_id": msg.SenderID,
			"chat_id":   msg.ChatID,
		})

	// Parse origin channel from chat_id (format: "channel:chat_id")
	var originChannel string
	if idx := strings.Index(msg.ChatID, ":"); idx > 0 {
		originChannel = msg.ChatID[:idx]
	} else {
		// Fallback
		originChannel = "cli"
	}

	// Extract subagent result from message content
	// Format: "Task 'label' completed.\n\nResult:\n<actual content>"
	content := msg.Content
	if idx := strings.Index(content, "Result:\n"); idx >= 0 {
		content = content[idx+8:] // Extract just the result part
	}

	// Skip internal channels - only log, don't send to user
	if constants.IsInternalChannel(originChannel) {
		logger.InfoCF("agent", "Subagent completed (internal channel)",
			map[string]interface{}{
				"sender_id":   msg.SenderID,
				"content_len": len(content),
				"channel":     originChannel,
			})
		return "", nil
	}

	// The finished task's answer goes to the chat that asked for it.
	logger.InfoCF("agent", "Subagent completed",
		map[string]interface{}{
			"sender_id":   msg.SenderID,
			"channel":     originChannel,
			"content_len": len(content),
		})

	if content = strings.TrimSpace(content); content != "" && !strings.Contains(content, SilentReplyToken) {
		al.bus.PublishOutbound(bus.OutboundMessage{Channel: originChannel, ChatID: strings.TrimPrefix(msg.ChatID, originChannel+":"), Content: content})
	}
	return "", nil
}

// runAgentLoop is the core message processing logic.
// It handles context building, LLM calls, tool execution, and response handling.
func (al *AgentLoop) runAgentLoop(ctx context.Context, opts processOptions) (string, error) {
	debuglog.Default.Addf("turn", "chat=%s session=%s mode=%s personality=%v user=%q",
		opts.ChatID, opts.SessionKey, opts.InputMode, opts.Metadata["personality"] != "", debuglog.Clip(opts.UserMessage, 160))
	// 0. Record last channel for heartbeat notifications (skip internal channels)
	if opts.Channel != "" && opts.ChatID != "" {
		// Don't record internal channels (cli, system, subagent)
		if !constants.IsInternalChannel(opts.Channel) {
			channelKey := fmt.Sprintf("%s:%s", opts.Channel, opts.ChatID)
			clientType := ""
			if opts.Metadata != nil {
				clientType = opts.Metadata["client_type"]
			}
			if clientType != "" {
				if err := al.state.SetLastChannelWithType(channelKey, clientType); err != nil {
					logger.WarnCF("agent", "Failed to record last channel: %v", map[string]interface{}{"error": err.Error()})
				}
			} else {
				if err := al.RecordLastChannel(channelKey); err != nil {
					logger.WarnCF("agent", "Failed to record last channel: %v", map[string]interface{}{"error": err.Error()})
				}
			}
			// Record per-channel chatID for cross-channel messaging
			if err := al.state.SetChannelChatID(opts.Channel, opts.ChatID); err != nil {
				logger.WarnCF("agent", "Failed to record channel chatID", map[string]interface{}{"error": err.Error()})
			}
		}
	}

	// Use locale from opts (set by processMessage), default to "en"
	locale := opts.Locale
	if locale == "" {
		locale = "en"
	}

	// 1. Update tool contexts
	al.updateToolContexts(opts.Channel, opts.ChatID, opts.Metadata)

	// 2. Build messages (skip history for heartbeat)
	var history []providers.Message
	var summary string
	if isDailyReview(opts) {
		opts.NoHistory = true // each report stands alone; old reports only bloat the request (413 on small plans)
	}
	if !opts.NoHistory {
		history = dropHeartbeatNoise(al.sessions.GetHistory(opts.SessionKey))
		summary = al.sessions.GetSummary(opts.SessionKey)
	}
	messages := al.contextBuilder.BuildMessages(
		history,
		summary,
		opts.UserMessage,
		opts.Media,
		opts.Channel,
		opts.ChatID,
		opts.InputMode,
		opts.ResolvedUser,
	)
	applyPersonality(messages, opts.Metadata["personality"])
	applyAssistantMode(ctx, messages)

	// 3. Save user message to session (with media if present)
	userContent := opts.UserMessage
	if len(opts.Media) > 0 {
		paths := PersistMedia(opts.Media, al.mediaDir)
		for _, p := range paths {
			userContent += fmt.Sprintf("\n[Image: %s]", p)
		}
	}
	al.sessions.AddFullMessage(opts.SessionKey, providers.Message{
		Role:    "user",
		Content: userContent,
		Media:   opts.Media,
	})

	// 4. Emit thinking status
	thinkingLabel := i18n.T(locale, "status.thinking")
	if opts.showsProgress() {
		al.bus.PublishOutbound(bus.OutboundMessage{
			Channel: opts.Channel,
			ChatID:  opts.ChatID,
			Content: thinkingLabel,
			Type:    "status",
		})
	}

	al.thought(opts, startThought(opts))

	// Start heartbeat goroutine - resend current status every 10s
	var currentStatus atomic.Value
	currentStatus.Store(thinkingLabel)
	heartbeatCtx, heartbeatCancel := context.WithCancel(ctx)
	defer heartbeatCancel()

	if opts.showsProgress() {
		go func() {
			ticker := time.NewTicker(10 * time.Second)
			defer ticker.Stop()
			for {
				select {
				case <-heartbeatCtx.Done():
					return
				case <-ticker.C:
					if status, ok := currentStatus.Load().(string); ok && status != "" {
						al.bus.PublishOutbound(bus.OutboundMessage{
							Channel: opts.Channel,
							ChatID:  opts.ChatID,
							Content: status,
							Type:    "status",
						})
					}
				}
			}
		}()
	}

	// 5. Run LLM iteration loop
	var (
		finalContent, calCard string
		iteration             int
		err                   error
		composed              bool
	)
	if isDailyReview(opts) {
		// The daily brief is built from small per-section requests, each with its own tool, then joined.
		finalContent, composed = al.composeDailyBrief(ctx, opts)
		iteration = 1
	}
	if !composed {
		finalContent, calCard, iteration, err = al.runLLMIteration(ctx, messages, opts, &currentStatus)
	}

	if ctx.Err() != nil {
		if !al.queueMessages {
			al.sessions.AddMessage(opts.SessionKey, "assistant", i18n.T(locale, "status.interrupted"))
			_ = al.sessions.Save(opts.SessionKey)
		}
		return "", nil
	}

	if err != nil {
		return "", err
	}

	// Handle NO_REPLY token — suppress sending to user
	if strings.TrimSpace(finalContent) == SilentReplyToken {
		// Someone typing or talking in the app always gets an answer, unless a tool already gave one.
		reply := ""
		if opts.MustReply && !answeredByTool(al.sessions.GetHistory(opts.SessionKey)) {
			reply = i18n.T(locale, "agent.no_reply")
			al.sessions.AddMessage(opts.SessionKey, "assistant", reply)
		} else {
			al.sessions.AddMessage(opts.SessionKey, "assistant", "[silent]")
		}
		_ = al.sessions.Save(opts.SessionKey)
		if opts.EnableSummary {
			al.maybeSummarize(opts.SessionKey, opts.Channel, opts.ChatID, locale)
		}
		return reply, nil
	}

	// The heartbeat acknowledgement belongs to scheduled checks only. If a model blurts it out in a normal chat, drop it.
	if opts.SessionKey != "heartbeat" {
		finalContent = StripHeartbeatToken(finalContent)
	}

	// 5. Handle empty response
	if finalContent == "" {
		finalContent = opts.DefaultResponse
	}

	// 6. Save final assistant message to session
	al.sessions.AddMessage(opts.SessionKey, "assistant", finalContent)
	_ = al.sessions.Save(opts.SessionKey)

	// 7. Optional: summarization
	if opts.EnableSummary {
		al.maybeSummarize(opts.SessionKey, opts.Channel, opts.ChatID, locale)
	}

	// Only the app can draw the calendar card; other channels get plain text.
	if opts.Channel != "websocket" {
		calCard = ""
	}

	// 8. Optional: send response via bus
	if opts.SendResponse {
		al.bus.PublishOutbound(bus.OutboundMessage{
			Channel: opts.Channel,
			ChatID:  opts.ChatID,
			Content: finalContent + calCard,
		})
	}

	// 9. Log response
	responsePreview := utils.Truncate(finalContent, 120)
	logger.InfoCF("agent", fmt.Sprintf("Response: %s", responsePreview),
		map[string]interface{}{
			"session_key":  opts.SessionKey,
			"iterations":   iteration,
			"final_length": len(finalContent),
		})

	// The caller publishes this text; the card rides along but was kept out of the session above.
	return finalContent + calCard, nil
}

// runLLMIteration executes the LLM call loop with tool handling.
// Returns the final content, an optional calendar-card marker for the app, the iteration count, and any error.
func (al *AgentLoop) runLLMIteration(ctx context.Context, messages []providers.Message, opts processOptions, currentStatus *atomic.Value) (string, string, int, error) {
	iteration := 0
	turnStart := time.Now() // one clock per turn, so iterations share a cached prefix
	var finalContent string
	var cardEvents []cardEvent // events of the latest calendar lookup, drawn as a day view in the app
	usedAndroidCats := map[string]bool{}
	// What the tools already did this turn, in words. If a later model call fails (rate limit, no tokens),
	// this is the answer: the work is done, so the user must not be told it failed.
	var doneNotes []string
	createdEvents := map[string]bool{} // events already added this turn (title + day), so none is added twice
	lastOK := ""                       // first line of the latest successful device-tool result, used when there is no better note
	var ledger stepLedger              // every change tried this turn, and whether it worked
	answered := false                  // false when the loop ran out of iterations
	toolsCalled, corrected := false, false

	// Use locale from opts (set by processMessage), default to "en"
	locale := opts.Locale
	if locale == "" {
		locale = "en"
	}

	for iteration < al.maxIterations {
		iteration++

		// Cancellation checkpoint at start of each iteration
		select {
		case <-ctx.Done():
			return finalContent, "", iteration, ctx.Err()
		default:
		}

		logger.DebugCF("agent", "LLM iteration",
			map[string]interface{}{
				"iteration": iteration,
				"max":       al.maxIterations,
			})

		// Only advertise the android categories this request can plausibly need; the full
		// 47-action schema otherwise costs thousands of tokens on every LLM call.
		al.focusAndroidTools(messages, usedAndroidCats)

		// Build tool definitions
		providerToolDefs := al.modeToolDefs(ctx)
		allToolDefs := providerToolDefs
		if !isDailyReview(opts) {
			providerToolDefs = focusToolGroups(messages, providerToolDefs)
		} else {
			// The briefing only reads calendar, notifications, location, music, weather and reminders. Offering
			// all ~18 tools with the full phone schema made small plans answer 413 and the report came out empty.
			if at, ok := al.androidTool(); ok {
				at.SetFocus(dailyReviewCategories)
			}
			providerToolDefs = al.tools.ToProviderDefs()
			providerToolDefs = keepTools(providerToolDefs, "android", "weather", "memory")
			allToolDefs = providerToolDefs
		}
		debuglog.Default.Addf("offer", "iter=%d model=%s msgs=%d tools=%s android=%s",
			iteration, al.model, len(messages), toolDefNames(providerToolDefs), al.androidOffer())

		// Log LLM request details
		logger.DebugCF("agent", "LLM request",
			map[string]interface{}{
				"iteration":         iteration,
				"model":             al.model,
				"messages_count":    len(messages),
				"tools_count":       len(providerToolDefs),
				"max_tokens":        al.maxTokens,
				"temperature":       al.temperature,
				"system_prompt_len": len(messages[0].Content),
			})

		if logger.GetLevel() <= logger.DEBUG { // formatting every message is wasted work otherwise
			// Log full messages (detailed)
			logger.DebugCF("agent", "Full LLM request",
				map[string]interface{}{
					"iteration":     iteration,
					"messages_json": formatMessagesForLog(messages),
					"tools_json":    formatToolsForLog(providerToolDefs),
				})
		}

		var response *providers.LLMResponse
		var err error
		shrunk := false

		// Retry loop for context/token errors
		maxRetries := 2
		for retry := 0; retry <= maxRetries; retry++ {
			llmOpts := map[string]interface{}{
				"max_tokens": al.maxTokens,
			}
			if al.temperature > 0 {
				llmOpts["temperature"] = al.temperature
			}
			if iteration == 1 {
				al.thought(opts, "Asking the model what to do")
			} else {
				al.thought(opts, "Reading the results and deciding the next step")
			}
			sent := messages
			if iteration >= 2 {
				sent = ledger.withProgress(messages) // lets another model continue after a swap
			}
			response, err = al.callLLM(ctx, withClock(sent, turnStart), providerToolDefs, llmOpts, opts)

			if err == nil {
				break // Success
			}

			errMsg := strings.ToLower(err.Error())

			// Request cancellation (e.g. user sent a new message) is not a context
			// window error — break out of the retry loop immediately.
			// The caller's ctx.Err() check (line ~530) will handle the cancel gracefully.
			if ctx.Err() != nil {
				break
			}

			// The model called a tool that was left out to save tokens: offer everything, once.
			if len(providerToolDefs) < len(allToolDefs) && calledUnofferedTool(errMsg) {
				providerToolDefs = allToolDefs
				retry--
				continue
			}

			// Too big for this plan: send less, once. The saved chat is left alone.
			if tooLarge(errMsg) {
				if !shrunk {
					shrunk = true
					messages = shrinkOutgoing(messages)
					continue
				}
				break
			}

			// Check for context window errors (provider specific, but usually contain "token" or "invalid")
			// A rate limit ("tokens per minute") or a timeout is not a full context window.
			isContextError := !providers.Transient(err) && (strings.Contains(errMsg, "token") ||
				strings.Contains(errMsg, "context") ||
				strings.Contains(errMsg, "invalidparameter") ||
				strings.Contains(errMsg, "length"))

			if isContextError && retry < maxRetries {
				logger.WarnCF("agent", "Context window error detected, attempting compression", map[string]interface{}{
					"error": err.Error(),
					"retry": retry,
				})

				// Notify user on first retry only
				if retry == 0 && !constants.IsInternalChannel(opts.Channel) && opts.SendResponse && al.showWarnings {
					al.bus.PublishOutbound(bus.OutboundMessage{
						Channel: opts.Channel,
						ChatID:  opts.ChatID,
						Content: i18n.T(locale, "agent.context_window_warning"),
						Type:    "warning",
					})
				}

				// Force compression
				al.forceCompression(opts.SessionKey)

				// Rebuild messages with compressed history
				// Note: We need to reload history from session manager because forceCompression changed it
				newHistory := dropHeartbeatNoise(al.sessions.GetHistory(opts.SessionKey))
				newSummary := al.sessions.GetSummary(opts.SessionKey)

				// Rebuild from Session History ONLY.
				// Pass empty string as "currentMessage" to BuildMessages
				// because the "current message" is already saved in history (step 3 of runAgentLoop).
				messages = al.contextBuilder.BuildMessages(
					newHistory,
					newSummary,
					"", // Empty because history already contains the relevant messages
					nil,
					opts.Channel,
					opts.ChatID,
					opts.InputMode,
					opts.ResolvedUser,
				)
				applyPersonality(messages, opts.Metadata["personality"])
				applyAssistantMode(ctx, messages)

				continue
			}

			// Real error or success, break loop
			break
		}

		if err != nil {
			debuglog.Default.Addf("error", "LLM call failed: %s", debuglog.Clip(err.Error(), 400))
			logger.ErrorCF("agent", "LLM call failed",
				map[string]interface{}{
					"iteration": iteration,
					"error":     err.Error(),
				})
			// The tools already did the work and only the model's wording failed: finish from their results.
			if ledger.needsReport() && ctx.Err() == nil {
				finalContent = ledger.report(locale, i18n.T(locale, "agent.steps_no_model"))
				debuglog.Default.Addf("finish", "model failed mid-task; replying from the ledger: %q", debuglog.Clip(finalContent, 300))
				return finalContent, calendarCardMarker(cardEvents), iteration, nil
			}
			if len(doneNotes) == 0 && lastOK != "" {
				doneNotes = []string{lastOK}
			}
			if len(doneNotes) > 0 && ctx.Err() == nil {
				finalContent = strings.Join(doneNotes, " ")
				debuglog.Default.Addf("finish", "model failed after the work was done; replying from tool results: %q", debuglog.Clip(finalContent, 160))
				return finalContent, calendarCardMarker(cardEvents), iteration, nil
			}
			return "", "", iteration, fmt.Errorf("LLM call failed after retries: %w", err)
		}

		if u := response.Usage; u != nil {
			debuglog.Default.Addf("tokens", "iter=%d prompt=%d reply=%d", iteration, u.PromptTokens, u.CompletionTokens)
		}
		debuglog.Default.Addf("reply", "iter=%d text=%q tool_calls=%s", iteration,
			debuglog.Clip(response.Content, 200), toolCallsForLog(response.ToolCalls))

		// A step list runs as separate calls, so every check below applies to each step on its own. History and
		// the rate limit keep the model's own calls: one assistant message, one result per call.
		modelCalls := response.ToolCalls
		calls, origin, fromSteps, lastSteps := tools.ExpandSteps(modelCalls)
		response.ToolCalls = calls

		// Check if no tool calls - we're done
		if len(response.ToolCalls) == 0 {
			finalContent = response.Content
			if !toolsCalled && claimsWithoutAction(opts.UserMessage, finalContent) {
				debuglog.Default.Addf("error", "reply claimed an action but no tool ran: %q", debuglog.Clip(finalContent, 160))
				if !corrected && iteration < al.maxIterations {
					corrected = true
					messages = append(messages, providers.Message{Role: "assistant", Content: finalContent},
						providers.Message{Role: "user", Content: claimCorrection})
					continue
				}
				finalContent = i18n.T(locale, "agent.not_done_claim")
			}
			answered = true
			al.thought(opts, "Writing the answer")
			logger.InfoCF("agent", "LLM response without tool calls (direct answer)",
				map[string]interface{}{
					"iteration":     iteration,
					"content_chars": len(finalContent),
				})
			break
		}

		toolsCalled = true

		// Log tool calls
		toolNames := make([]string, 0, len(response.ToolCalls))
		for _, tc := range response.ToolCalls {
			toolNames = append(toolNames, tc.Name)
		}
		logger.InfoCF("agent", "LLM requested tool calls",
			map[string]interface{}{
				"tools":     toolNames,
				"count":     len(response.ToolCalls),
				"iteration": iteration,
			})

		// "Next week" and weekday names in the user's words decide a calendar lookup's range, not the model's guess.
		for _, tc := range response.ToolCalls {
			if tc.Name == "android" && fixQueryRange(opts.UserMessage, tc.Arguments, time.Now()) {
				debuglog.Default.Addf("fix", "calendar lookup range follows what you asked: %v - %v", tc.Arguments["start_time"], tc.Arguments["end_time"])
			}
		}

		// Build assistant message with tool calls
		assistantMsg := providers.Message{
			Role:    "assistant",
			Content: response.Content,
		}
		for _, tc := range modelCalls {
			argumentsJSON, _ := json.Marshal(tc.Arguments)
			assistantMsg.ToolCalls = append(assistantMsg.ToolCalls, providers.ToolCall{
				ID:   tc.ID,
				Type: "function",
				Function: &providers.FunctionCall{
					Name:      tc.Name,
					Arguments: string(argumentsJSON),
				},
			})
		}
		messages = append(messages, assistantMsg)

		// Save assistant message with tool calls to session
		al.sessions.AddFullMessage(opts.SessionKey, assistantMsg)

		// Rate-limit check up front (once per call the model made), then run independent calls concurrently.
		callErrs := make([]error, len(modelCalls))
		for i, tc := range modelCalls {
			if callErrs[i] = al.rateLimiter.checkToolCall(); callErrs[i] != nil {
				debuglog.Default.Addf("tool", "%s %s -> error=true refused: %v", tc.Name,
					debuglog.Clip(fmt.Sprint(tc.Arguments), 160), callErrs[i])
			}
		}
		limitErrs := make([]error, len(response.ToolCalls))
		for i := range response.ToolCalls {
			limitErrs[i] = callErrs[origin[i]]
		}
		// Events of a weekly repeat on the wrong weekday are refused before anything of their call runs.
		refused := offDayRefusals(opts.UserMessage, calls, origin)
		var prefetched map[int]*tools.ToolResult
		if !fromSteps && len(calls) == len(modelCalls) && len(refused) == 0 { // steps and repeats run strictly in order
			prefetched = al.prefetchParallel(ctx, response.ToolCalls, limitErrs, opts)
		}
		stepFailed, allChanges, recorded := false, true, 0
		outputs, media := make([][]string, len(modelCalls)), make([][]string, len(modelCalls))
		record := func(idx int, content string, files []string) {
			i := origin[idx]
			outputs[i], media[i] = append(outputs[i], content), append(media[i], files...)
		}
		// saveResults adds one tool message per call the model made, in call order.
		saveResults := func() {
			for i, tc := range modelCalls {
				msg := providers.Message{Role: "tool", Content: joinStepResults(outputs[i]), Media: media[i], ToolCallID: tc.ID}
				messages = append(messages, msg)
				al.sessions.AddFullMessage(opts.SessionKey, msg)
			}
		}

		// Execute tool calls
		fastTexts := make([]string, 0, len(response.ToolCalls))
		for idx, tc := range response.ToolCalls {
			if tc.Name == "android" {
				if a, _ := tc.Arguments["action"].(string); a != "" {
					if c := tools.ActionCategory(a); c != "" {
						usedAndroidCats[c] = true
					}
				}
			}
			// Check tool call rate limit
			if err := limitErrs[idx]; err != nil {
				logger.WarnCF("agent", "Tool call rate limited",
					map[string]interface{}{
						"tool":      tc.Name,
						"iteration": iteration,
					})
				content := i18n.Tf(locale, "agent.rate_limited_tool", err)
				record(idx, content, nil)
				stepFailed = true
				if tools.ChangesSomething(tc.Name, tc.Arguments) {
					ledger.add(iteration, tc.Name, tc.Arguments, content, false)
				}
				continue
			}
			if why, ok := refused[origin[idx]]; ok {
				if len(outputs[origin[idx]]) == 0 {
					record(idx, why, nil)
					debuglog.Default.Addf("fix", "events refused: %s", debuglog.Clip(why, 240))
				}
				stepFailed = true
				continue
			}
			if fromSteps && stepFailed && tools.IsDeletion(tc.Arguments) {
				record(idx, tools.SkippedDeletion, nil)
				ledger.add(iteration, tc.Name, tc.Arguments, tools.SkippedDeletion, false)
				continue
			}

			// Log tool call with arguments preview
			argsJSON, _ := json.Marshal(tc.Arguments)
			argsPreview := utils.Truncate(string(argsJSON), 200)
			logger.InfoCF("agent", fmt.Sprintf("Tool call: %s(%s)", tc.Name, argsPreview),
				map[string]interface{}{
					"tool":      tc.Name,
					"iteration": iteration,
				})

			// Create async callback for tools that implement AsyncTool
			// NOTE: Following openclaw's design, async tools do NOT send results directly to users.
			// Instead, they notify the agent via PublishInbound, and the agent decides
			// whether to forward the result to the user (in processSystemMessage).
			asyncCallback := func(callbackCtx context.Context, result *tools.ToolResult) {
				// Log the async completion but don't send directly to user
				// The agent will handle user notification via processSystemMessage
				if !result.Silent && result.ForUser != "" {
					logger.InfoCF("agent", "Async tool completed, agent will handle notification",
						map[string]interface{}{
							"tool":        tc.Name,
							"content_len": len(result.ForUser),
						})
				}
			}

			// Weekdays in the user's own words are the truth: fix or split the model's event dates in code.
			var eventPlan []map[string]interface{}
			if tc.Name == "android" {
				eventPlan = planWeekdayEvents(opts.UserMessage, tc.Arguments, time.Now())
				if eventPlan != nil {
					debuglog.Default.Addf("fix", "event dates follow the weekdays you named: %d event(s) from %v", len(eventPlan), tc.Arguments["start_time"])
				}
			}

			// Emit tool use status indicator
			if opts.showsProgress() {
				if label := statusLabel(tc.Name, tc.Arguments, locale); label != "" {
					currentStatus.Store(label)
					al.bus.PublishOutbound(bus.OutboundMessage{
						Channel: opts.Channel,
						ChatID:  opts.ChatID,
						Content: label,
						Type:    "status",
					})
				}
			}

			var toolResult *tools.ToolResult
			toolStart := time.Now()
			plannedText := ""
			if a, _ := tc.Arguments["action"].(string); tc.Name == "android" && a == "create_event" && eventPlan == nil && createdEvents[eventKey(tc.Arguments)] {
				toolResult = &tools.ToolResult{ForLLM: "Already added."}
			} else if eventPlan != nil {
				var texts []string
				for _, ev := range eventPlan {
					if createdEvents[eventKey(ev)] {
						continue
					}
					r := al.tools.ExecuteWithContext(ctx, tc.Name, ev, opts.Channel, opts.ChatID, asyncCallback)
					toolResult = r
					if r.IsError || r.Err != nil {
						break
					}
					createdEvents[eventKey(ev)] = true
					if t, ok := eventAddedReply(ev); ok {
						texts = append(texts, t)
					}
				}
				if toolResult == nil {
					toolResult = &tools.ToolResult{ForLLM: "Already added."}
				} else if !toolResult.IsError && toolResult.Err == nil && len(texts) > 0 {
					plannedText = strings.Join(texts, " ")
				}
				tc.Arguments = eventPlan[0]
			} else if r, ok := prefetched[idx]; ok {
				toolResult = r
			} else {
				toolResult = al.tools.ExecuteWithContext(ctx, tc.Name, tc.Arguments, opts.Channel, opts.ChatID, asyncCallback)
				if a, _ := tc.Arguments["action"].(string); tc.Name == "android" && a == "create_event" && !toolResult.IsError && toolResult.Err == nil {
					createdEvents[eventKey(tc.Arguments)] = true
				}
			}
			debuglog.Default.Addf("tool", "%s %s -> error=%v %dms %q", tc.Name, debuglog.Clip(fmt.Sprint(tc.Arguments), 160),
				toolResult.IsError, time.Since(toolStart).Milliseconds(), debuglog.Clip(toolResult.ForLLM, 240))

			al.thought(opts, toolThought(tc.Name, tc.Arguments, locale, toolResult.IsError || toolResult.Err != nil, time.Since(toolStart)))

			failed := toolResult.IsError || toolResult.Err != nil
			stepFailed = stepFailed || failed
			if !tools.ChangesSomething(tc.Name, tc.Arguments) {
				allChanges = false
			} else if toolResult.ForLLM != "Already added." {
				ledger.add(iteration, tc.Name, tc.Arguments, toolResult.ForLLM, !failed)
				recorded++
			}

			// Send ForUser content to user immediately if not Silent
			if !toolResult.Silent && toolResult.ForUser != "" && opts.SendResponse {
				al.bus.PublishOutbound(bus.OutboundMessage{
					Channel: opts.Channel,
					ChatID:  opts.ChatID,
					Content: toolResult.ForUser,
				})
				logger.DebugCF("agent", "Sent tool result to user",
					map[string]interface{}{
						"tool":        tc.Name,
						"content_len": len(toolResult.ForUser),
					})
			}

			if !toolResult.IsError && toolResult.Err == nil && tc.Name == "android" {
				if line, _, _ := strings.Cut(strings.TrimSpace(toolResult.ForLLM), "\n"); line != "" && len([]rune(line)) <= maxFastReplyChars {
					lastOK = line
				}
			}

			if !toolResult.IsError && toolResult.Err == nil && isEventQuery(tc.Name, tc.Arguments) {
				cardEvents = parseEventsResult(toolResult.ForLLM)
			}
			if a, _ := tc.Arguments["action"].(string); !failed && tc.Name == "android" &&
				tools.ActionCategory(a) == "calendar" && tools.ChangesSomething(tc.Name, tc.Arguments) {
				cardEvents = nil // the looked up events have changed: the app must not draw them
			}

			if plannedText != "" {
				fastTexts = append(fastTexts, plannedText)
				doneNotes = append(doneNotes, plannedText)
			} else if toolResult.ForLLM == "Already added." {
				fastTexts = append(fastTexts, "") // nothing more to say: it was said for the first one
			} else if txt, ok := fastReplyFor(tc.Name, tc.Arguments, toolResult.ForLLM, toolResult.IsError || toolResult.Err != nil); ok {
				fastTexts = append(fastTexts, txt)
				doneNotes = append(doneNotes, txt)
			} else if txt, ok := fastCalendarReply(locale, opts.Channel, opts.InputMode, cardEvents, isEventQuery(tc.Name, tc.Arguments) && !failed && !asksForChange(opts.UserMessage)); ok {
				// The app draws the events as a day view, so a one-line lead-in is enough.
				fastTexts = append(fastTexts, txt)
				doneNotes = append(doneNotes, txt)
			}

			// Determine content for LLM based on tool result
			contentForLLM := toolResult.ForLLM
			if contentForLLM == "" && toolResult.Err != nil {
				contentForLLM = toolResult.Err.Error()
			}

			// Persist media files from tool results (e.g. screenshots)
			if len(toolResult.Media) > 0 {
				paths := PersistMedia(toolResult.Media, al.mediaDir)
				for _, p := range paths {
					contentForLLM += fmt.Sprintf("\n[Image: %s]", p)
				}
			}

			record(idx, contentForLLM, toolResult.Media)

			// Cancellation checkpoint after each tool execution. What already ran is saved, so the next turn knows.
			if ctx.Err() != nil {
				for k := idx + 1; k < len(response.ToolCalls); k++ {
					content := "Not run: the request was cancelled."
					if r, ok := prefetched[k]; ok {
						content = r.ForLLM
					}
					record(k, content, nil)
				}
				saveResults()
				return finalContent, "", iteration, ctx.Err()
			}
		}
		saveResults()

		// The model said these steps were all that was left, and they all worked: code writes the report.
		if al.fastActions && lastSteps && allChanges && !stepFailed && recorded > 0 && !isDailyReview(opts) {
			// Their own wording only when these few steps are the whole turn.
			if len(fastTexts) == len(response.ToolCalls) && len(response.ToolCalls) <= 3 && len(ledger) == recorded {
				finalContent = strings.TrimSpace(strings.Join(nonEmpty(fastTexts), " "))
			} else {
				finalContent = ledger.summary(locale)
			}
			answered = true
			debuglog.Default.Addf("fast", "all steps done, replied without another model call: %q", debuglog.Clip(finalContent, 300))
			break
		}

		// Every call of the first step was a simple device action that succeeded: answer with the results
		// instead of paying for another model round trip. Later steps, or a steps call not marked last, mean a longer task that may not be done.
		if al.fastActions && iteration == 1 && fromSteps == lastSteps && len(fastTexts) == len(response.ToolCalls) && !isDailyReview(opts) {
			finalContent = strings.TrimSpace(strings.Join(nonEmpty(fastTexts), " "))
			if line, ok := ledger.series(locale); ok { // a repeat: one line, not a sentence per date
				finalContent = line
			}
			debuglog.Default.Addf("fast", "replied from tool result without a second model call: %q", debuglog.Clip(finalContent, 160))
			answered = true
			break
		}
	}

	if !answered && len(ledger) > 0 {
		finalContent = ledger.report(locale, i18n.Tf(locale, "agent.steps_max_rounds", iteration))
	}

	return finalContent, calendarCardMarker(cardEvents), iteration, nil
}

// joinStepResults is the result of one model call: plain for a single step, numbered for a step list.
func joinStepResults(results []string) string {
	if len(results) == 1 {
		return results[0]
	}
	lines := make([]string, len(results))
	for i, r := range results {
		lines[i] = fmt.Sprintf("%d. %s", i+1, r)
	}
	return strings.Join(lines, "\n")
}

func nonEmpty(in []string) []string {
	var out []string
	for _, s := range in {
		if s != "" {
			out = append(out, s)
		}
	}
	return out
}

// updateToolContexts updates the context for tools that need channel/chatID info.
func (al *AgentLoop) updateToolContexts(channel, chatID string, metadata map[string]string) {
	// Use ContextualTool interface instead of type assertions
	if tool, ok := al.tools.Get("message"); ok {
		if mt, ok := tool.(tools.ContextualTool); ok {
			mt.SetContext(channel, chatID)
		}
	}
	if tool, ok := al.tools.Get("spawn"); ok {
		if st, ok := tool.(tools.ContextualTool); ok {
			st.SetContext(channel, chatID)
		}
	}
	if tool, ok := al.tools.Get("subagent"); ok {
		if st, ok := tool.(tools.ContextualTool); ok {
			st.SetContext(channel, chatID)
		}
	}
	if tool, ok := al.tools.Get("android"); ok {
		if ct, ok := tool.(tools.ContextualTool); ok {
			ct.SetContext(channel, chatID)
		}
		if at, ok := tool.(*tools.AndroidTool); ok {
			if metadata != nil {
				at.SetClientType(metadata["client_type"])
			} else {
				at.SetClientType("")
			}
		}
	}
	if tool, ok := al.tools.Get("exit"); ok {
		if et, ok := tool.(*tools.ExitTool); ok {
			et.SetContext(channel, chatID)
			if metadata != nil {
				et.SetInputMode(metadata["input_mode"])
			} else {
				et.SetInputMode("")
			}
		}
	}
}

// maybeSummarize triggers summarization if the session history exceeds thresholds.
func (al *AgentLoop) maybeSummarize(sessionKey, channel, chatID, locale string) {
	newHistory := al.sessions.GetHistory(sessionKey)
	tokenEstimate := al.estimateTokens(newHistory)
	// Small plans refuse long requests well before the context window fills.
	threshold := min(al.contextWindow*75/100, 12000)

	if len(newHistory) > 40 || tokenEstimate > threshold {
		if _, loading := al.summarizing.LoadOrStore(sessionKey, true); !loading {
			go func() {
				defer al.summarizing.Delete(sessionKey)
				// Notify user about optimization if not an internal channel
				if !constants.IsInternalChannel(channel) && al.showWarnings {
					al.bus.PublishOutbound(bus.OutboundMessage{
						Channel: channel,
						ChatID:  chatID,
						Content: i18n.T(locale, "agent.memory_threshold_warning"),
						Type:    "warning",
					})
				}
				al.summarizeSession(sessionKey)
			}()
		}
	}
}

// forceCompression aggressively reduces context when the limit is hit.
// It drops the oldest 50% of messages (keeping system prompt and last user message).
func (al *AgentLoop) forceCompression(sessionKey string) {
	history := al.sessions.GetHistory(sessionKey)
	if len(history) <= 4 {
		return
	}

	// Keep system prompt (usually [0]) and the very last message (user's trigger)
	// We want to drop the oldest half of the *conversation*
	// Assuming [0] is system, [1:] is conversation
	conversation := history[1 : len(history)-1]
	if len(conversation) == 0 {
		return
	}

	// Helper to find the mid-point of the conversation
	mid := len(conversation) / 2

	// Adjust mid so we don't split in the middle of a tool_calls/tool group.
	// Both cases move mid forward to include the entire group in the dropped
	// portion, which maximises context freed by forceCompression.
	//
	// Case 1: mid lands on a "tool" message — advance past all consecutive
	//         tool messages so the group is dropped together with its
	//         preceding assistant (already in the dropped half).
	// Case 2: mid lands on an "assistant" with tool_calls — advance past
	//         the subsequent tool responses so the whole group is dropped.
	if mid < len(conversation) && conversation[mid].Role == "tool" {
		for mid < len(conversation) && conversation[mid].Role == "tool" {
			mid++
		}
	} else if mid < len(conversation) && conversation[mid].Role == "assistant" && len(conversation[mid].ToolCalls) > 0 {
		mid++
		for mid < len(conversation) && conversation[mid].Role == "tool" {
			mid++
		}
	}

	// Clamp: ensure we keep at least something and drop at least something
	if mid <= 0 {
		mid = 1
	}
	if mid >= len(conversation) {
		mid = len(conversation) - 1
	}

	droppedCount := mid
	// Clean up media files from dropped messages
	CleanupMediaFiles(conversation[:mid])
	keptConversation := conversation[mid:]

	newHistory := make([]providers.Message, 0)
	newHistory = append(newHistory, history[0]) // System prompt

	// Add a note about compression
	compressionNote := fmt.Sprintf("[System: Emergency compression dropped %d oldest messages due to context limit]", droppedCount)
	// If there was an existing summary, we might lose it if it was in the dropped part (which is just messages).
	// The summary is stored separately in session.Summary, so it persists!
	// We just need to ensure the user knows there's a gap.

	// Use "user" role for the compression note because some providers reject
	// "system" messages that appear after the initial system prompt.
	newHistory = append(newHistory, providers.Message{
		Role:    "user",
		Content: compressionNote,
	})

	newHistory = append(newHistory, keptConversation...)
	newHistory = append(newHistory, history[len(history)-1]) // Last message

	// Update session
	al.sessions.SetHistory(sessionKey, newHistory)
	_ = al.sessions.Save(sessionKey)

	logger.WarnCF("agent", "Forced compression executed", map[string]interface{}{
		"session_key":  sessionKey,
		"dropped_msgs": droppedCount,
		"new_count":    len(newHistory),
	})
}

// GetStartupInfo returns information about loaded tools and skills for logging.
func (al *AgentLoop) GetStartupInfo() map[string]interface{} {
	info := make(map[string]interface{})

	// Tools info
	tools := al.tools.List()
	info["tools"] = map[string]interface{}{
		"count": len(tools),
		"names": tools,
	}

	// Skills info
	info["skills"] = al.contextBuilder.GetSkillsInfo()

	return info
}

// formatMessagesForLog formats messages for logging
func formatMessagesForLog(messages []providers.Message) string {
	if len(messages) == 0 {
		return "[]"
	}

	var result string
	result += "[\n"
	for i, msg := range messages {
		result += fmt.Sprintf("  [%d] Role: %s\n", i, msg.Role)
		if len(msg.ToolCalls) > 0 {
			result += "  ToolCalls:\n"
			for _, tc := range msg.ToolCalls {
				result += fmt.Sprintf("    - ID: %s, Type: %s, Name: %s\n", tc.ID, tc.Type, tc.Name)
				if tc.Function != nil {
					result += fmt.Sprintf("      Arguments: %s\n", utils.Truncate(tc.Function.Arguments, 200))
				}
			}
		}
		if msg.Content != "" {
			content := utils.Truncate(msg.Content, 200)
			result += fmt.Sprintf("  Content: %s\n", content)
		}
		if msg.ToolCallID != "" {
			result += fmt.Sprintf("  ToolCallID: %s\n", msg.ToolCallID)
		}
		result += "\n"
	}
	result += "]"
	return result
}

// formatToolsForLog formats tool definitions for logging
func formatToolsForLog(tools []providers.ToolDefinition) string {
	if len(tools) == 0 {
		return "[]"
	}

	var result string
	result += "[\n"
	for i, tool := range tools {
		result += fmt.Sprintf("  [%d] Type: %s, Name: %s\n", i, tool.Type, tool.Function.Name)
		result += fmt.Sprintf("      Description: %s\n", tool.Function.Description)
		if len(tool.Function.Parameters) > 0 {
			result += fmt.Sprintf("      Parameters: %s\n", utils.Truncate(fmt.Sprintf("%v", tool.Function.Parameters), 200))
		}
	}
	result += "]"
	return result
}

// summaryMaxTokens leaves room for thinking models, which spend the cap on thinking and return nothing.
const summaryMaxTokens = 4096

// summarizeSession summarizes the conversation history for a session.
func (al *AgentLoop) summarizeSession(sessionKey string) {
	ctx, cancel := context.WithTimeout(context.Background(), 120*time.Second)
	defer cancel()

	history := al.sessions.GetHistory(sessionKey)
	summary := al.sessions.GetSummary(sessionKey)

	// Keep last 4 messages for continuity
	if len(history) <= 4 {
		return
	}

	toSummarize := history[:len(history)-4]

	// Oversized Message Guard
	// Skip messages larger than 50% of context window to prevent summarizer overflow
	maxMessageTokens := al.contextWindow / 2
	validMessages := make([]providers.Message, 0)
	omitted := false

	for _, m := range toSummarize {
		if m.Role != "user" && m.Role != "assistant" {
			continue
		}
		// Estimate tokens for this message
		msgTokens := len(m.Content) / 2 // Use safer estimate here too (2.5 -> 2 for integer division safety)
		if msgTokens > maxMessageTokens {
			omitted = true
			continue
		}
		validMessages = append(validMessages, m)
	}

	if len(validMessages) == 0 {
		return
	}

	// Multi-Part Summarization
	// Split into two parts if history is significant
	var finalSummary string
	if len(validMessages) > 10 {
		mid := len(validMessages) / 2
		part1 := validMessages[:mid]
		part2 := validMessages[mid:]

		s1, err1 := al.summarizeBatch(ctx, part1, summary) // the old summary is carried forward
		s2, err2 := al.summarizeBatch(ctx, part2, "")
		if err1 != nil || err2 != nil {
			return // keep the history; the next turn tries again
		}

		// Merge them
		mergePrompt := fmt.Sprintf("Merge these two conversation summaries into one cohesive summary:\n\n1: %s\n\n2: %s", s1, s2)
		resp, err := al.provider.Chat(ctx, []providers.Message{{Role: "user", Content: mergePrompt}}, nil, al.model, map[string]interface{}{
			"max_tokens": summaryMaxTokens,
		})
		if err == nil {
			finalSummary = resp.Content
		} else {
			finalSummary = s1 + " " + s2
		}
	} else {
		var err error
		if finalSummary, err = al.summarizeBatch(ctx, validMessages, summary); err != nil {
			return
		}
	}
	if strings.TrimSpace(finalSummary) == "" {
		return
	}

	if omitted && finalSummary != "" {
		finalSummary += "\n[Note: Some oversized messages were omitted from this summary for efficiency.]"
	}

	// Messages that arrived while the model was summarizing are not in the summary: keep them too.
	keep := 4 + len(al.sessions.GetHistory(sessionKey)) - len(history)
	if keep < 4 {
		return // history was cut or cleared meanwhile
	}
	// Clean up media files from messages being summarized
	CleanupMediaFiles(toSummarize)
	al.sessions.SetSummary(sessionKey, finalSummary)
	al.sessions.TruncateHistory(sessionKey, keep)
	_ = al.sessions.Save(sessionKey)
}

// summarizeBatch summarizes a batch of messages.
func (al *AgentLoop) summarizeBatch(ctx context.Context, batch []providers.Message, existingSummary string) (string, error) {
	prompt := "Provide a concise summary of this conversation segment, preserving core context and key points.\n"
	if existingSummary != "" {
		prompt += "Existing context: " + existingSummary + "\n"
	}
	prompt += "\nCONVERSATION:\n"
	for _, m := range batch {
		prompt += fmt.Sprintf("%s: %s\n", m.Role, m.Content)
	}

	response, err := al.provider.Chat(ctx, []providers.Message{{Role: "user", Content: prompt}}, nil, al.model, map[string]interface{}{
		"max_tokens": summaryMaxTokens,
	})
	if err != nil {
		return "", err
	}
	return response.Content, nil
}

// estimateTokens estimates the number of tokens in a message list.
// Uses a safe heuristic of 2.5 characters per token to account for CJK and other
// overheads better than the previous 3 chars/token.
func (al *AgentLoop) estimateTokens(messages []providers.Message) int {
	totalChars := 0
	for _, m := range messages {
		totalChars += utf8.RuneCountInString(m.Content)
	}
	// 2.5 chars per token = totalChars * 2 / 5
	return totalChars * 2 / 5
}

func (al *AgentLoop) handleCommand(ctx context.Context, msg bus.InboundMessage, locale string) (string, bool) {
	content := strings.TrimSpace(msg.Content)
	if !strings.HasPrefix(content, "/") {
		return "", false
	}

	parts := strings.Fields(content)
	if len(parts) == 0 {
		return "", false
	}

	cmd := parts[0]
	args := parts[1:]

	switch cmd {
	case "/show":
		if len(args) < 1 {
			return i18n.T(locale, "cmd.show.usage"), true
		}
		switch args[0] {
		case "model":
			return i18n.Tf(locale, "agent.cmd.show.model", al.model), true
		case "channel":
			return i18n.Tf(locale, "agent.cmd.show.channel", msg.Channel), true
		default:
			return i18n.Tf(locale, "agent.cmd.show.unknown", args[0]), true
		}

	case "/list":
		if len(args) < 1 {
			return i18n.T(locale, "cmd.list.usage"), true
		}
		switch args[0] {
		case "models":
			return i18n.T(locale, "agent.cmd.list.models"), true
		case "channels":
			if al.channelManager == nil {
				return i18n.T(locale, "agent.cmd.channel_mgr_error"), true
			}
			channels := al.channelManager.GetEnabledChannels()
			if len(channels) == 0 {
				return i18n.T(locale, "agent.cmd.list.no_channels"), true
			}
			return i18n.Tf(locale, "agent.cmd.list.channels", strings.Join(channels, ", ")), true
		default:
			return i18n.Tf(locale, "agent.cmd.list.unknown", args[0]), true
		}

	case "/switch":
		if len(args) < 3 || args[1] != "to" {
			return i18n.T(locale, "agent.cmd.switch.usage"), true
		}
		target := args[0]
		value := args[2]

		switch target {
		case "model":
			oldModel := al.model
			al.model = value
			return i18n.Tf(locale, "agent.cmd.switch.model", oldModel, value), true
		case "channel":
			if al.channelManager == nil {
				return i18n.T(locale, "agent.cmd.channel_mgr_error"), true
			}
			if _, exists := al.channelManager.GetChannel(value); !exists && value != "cli" {
				return i18n.Tf(locale, "agent.cmd.switch.not_found", value), true
			}
			return i18n.Tf(locale, "agent.cmd.switch.channel", value), true
		default:
			return i18n.Tf(locale, "agent.cmd.switch.unknown", target), true
		}
	}

	return "", false
}

// focusAndroidTools restricts the android tool's advertised actions to the categories
// suggested by the latest user messages plus any already used in this turn.
// When nothing can be inferred it advertises everything, so capability is never lost.
func (al *AgentLoop) focusAndroidTools(messages []providers.Message, used map[string]bool) {
	tool, ok := al.tools.Get("android")
	if !ok {
		return
	}
	at, ok := tool.(*tools.AndroidTool)
	if !ok {
		return
	}
	set := map[string]bool{}
	for _, text := range recentUserTexts(messages) {
		for _, c := range tools.ClassifyAndroidCategories(text) {
			set[c] = true
		}
	}
	if len(set) == 0 {
		for _, c := range previousTurnCategories(messages) {
			set[c] = true
		}
	}
	if len(set) == 0 {
		at.SetFocus(nil)
		return
	}
	for c := range used {
		set[c] = true
	}
	cats := make([]string, 0, len(set))
	for c := range set {
		cats = append(cats, c)
	}
	at.SetFocus(cats)
}

// recentUserTexts are the latest user messages, which decide what a request is offered.
func recentUserTexts(messages []providers.Message) []string {
	var recent []string
	for i := len(messages) - 1; i >= 0 && len(recent) < 2; i-- {
		if messages[i].Role == "user" && messages[i].Content != "" {
			recent = append(recent, messages[i].Content)
		}
	}
	return recent
}

// previousTurnCategories are the categories of the android actions called in the turn before this one,
// including the actions inside a step list. A short follow-up ("yes, do it") names none itself.
func previousTurnCategories(messages []providers.Message) []string {
	var cats []string
	users := 0
	for i := len(messages) - 1; i >= 0 && users < 2; i-- {
		if messages[i].Role == "user" && messages[i].Content != "" {
			users++
		}
		if users != 1 {
			continue // still in this turn
		}
		for _, tc := range messages[i].ToolCalls {
			if tc.Function == nil || tc.Function.Name != "android" {
				continue
			}
			var args map[string]interface{}
			_ = json.Unmarshal([]byte(tc.Function.Arguments), &args)
			calls, _, _, _ := tools.ExpandSteps([]providers.ToolCall{{Name: "android", Arguments: args}})
			for _, call := range calls {
				if a, _ := call.Arguments["action"].(string); tools.ActionCategory(a) != "" {
					cats = append(cats, tools.ActionCategory(a))
				}
			}
		}
	}
	return cats
}

// focusToolGroups drops the optional tools this request has no use for. The input is not modified.
func focusToolGroups(messages []providers.Message, defs []providers.ToolDefinition) []providers.ToolDefinition {
	used := map[string]bool{}
	for _, m := range messages {
		for _, tc := range m.ToolCalls {
			if tc.Function != nil {
				used[tc.Function.Name] = true
			}
			used[tc.Name] = true
		}
	}
	unwanted := tools.UnwantedTools(recentUserTexts(messages), used, previousTurnCategories(messages))
	out := make([]providers.ToolDefinition, 0, len(defs))
	for _, d := range defs {
		if !unwanted[d.Function.Name] {
			out = append(out, d)
		}
	}
	return out
}

// calledUnofferedTool reports a provider rejecting a call to a tool that was not in the request.
func calledUnofferedTool(errMsg string) bool {
	return strings.Contains(errMsg, "tool_use_failed") || strings.Contains(errMsg, "was not in request.tools")
}

// prefetchParallel runs tool calls concurrently when the response contains several
// independent calls. Anything that depends on order (UI taps, device state, app
// launches) disables parallelism for the whole batch. Returns results keyed by index.
func (al *AgentLoop) prefetchParallel(ctx context.Context, calls []providers.ToolCall, limitErrs []error, opts processOptions) map[int]*tools.ToolResult {
	if len(calls) < 2 {
		return nil
	}
	for _, tc := range calls {
		if tc.Name == "android" {
			a, _ := tc.Arguments["action"].(string)
			if tools.IsOrderSensitive(a) {
				return nil
			}
		} else if !parallelSafeTool(tc.Name) {
			return nil
		}
	}
	results := make(map[int]*tools.ToolResult, len(calls))
	var mu sync.Mutex
	var wg sync.WaitGroup
	for i, tc := range calls {
		if limitErrs[i] != nil {
			continue
		}
		wg.Add(1)
		go func(i int, tc providers.ToolCall) {
			defer wg.Done()
			r := al.tools.ExecuteWithContext(ctx, tc.Name, tc.Arguments, opts.Channel, opts.ChatID, nil)
			mu.Lock()
			results[i] = r
			mu.Unlock()
		}(i, tc)
	}
	wg.Wait()
	return results
}

// parallelSafeTool lists read-only tools that can run side by side.
func parallelSafeTool(name string) bool {
	switch name {
	case "web_search", "web_fetch", "read_file", "list_dir", "weather", "read_email":
		return true
	}
	return false
}

// callLLM calls the provider, streaming text to the app as it is generated when the client
// supports it. Streaming problems fall back to a normal request, so it can only make
// replies appear sooner, never break them.
func (al *AgentLoop) callLLM(ctx context.Context, messages []providers.Message, defs []providers.ToolDefinition, llmOpts map[string]interface{}, opts processOptions) (*providers.LLMResponse, error) {
	sp, ok := al.provider.(providers.StreamingProvider)
	if !ok || opts.Quiet || opts.Channel != "websocket" || opts.InputMode == "voice" || opts.InputMode == "assistant" {
		return al.provider.Chat(ctx, messages, defs, al.modelFor(messages), llmOpts)
	}

	var pending strings.Builder
	var last time.Time
	streamed := false
	send := func(typ, content string) {
		al.bus.PublishOutbound(bus.OutboundMessage{Channel: opts.Channel, ChatID: opts.ChatID, Content: content, Type: typ})
	}
	var all strings.Builder
	flush := func() {
		// Hold the text back while it may still turn out to be the silent token.
		if strings.HasPrefix(SilentReplyToken, strings.TrimSpace(all.String())) {
			return
		}
		if pending.Len() > 0 {
			send("delta", pending.String())
			pending.Reset()
			last = time.Now()
		}
	}
	resp, err := sp.ChatStream(ctx, messages, defs, al.modelFor(messages), llmOpts, func(d string) {
		if d == "" {
			return
		}
		streamed = true
		all.WriteString(d)
		pending.WriteString(d)
		if time.Since(last) > 60*time.Millisecond {
			flush()
		}
	})
	flush()
	if err == nil && len(resp.ToolCalls) == 0 {
		return resp, nil // the final reply replaces the streamed text on the client
	}
	if streamed {
		send("delta_end", "") // drop partial or commentary text before tools run / fallback
	}
	if err == nil {
		return resp, nil
	}
	// A busy model was already waited for and retried by the manager; asking again would repeat all of it.
	if ctx.Err() != nil || (!streamed && providers.Transient(err)) {
		return nil, err
	}
	logger.WarnCF("agent", "Streaming failed, falling back to a normal request", map[string]interface{}{"error": err.Error()})
	return al.provider.Chat(ctx, messages, defs, al.modelFor(messages), llmOpts)
}

// modelFor picks the vision model when the latest user/tool message carries an image and one is
// configured; otherwise the normal model.
func (al *AgentLoop) modelFor(messages []providers.Message) string {
	if al.visionModel == "" {
		return al.model
	}
	for i := len(messages) - 1; i >= 0 && i >= len(messages)-3; i-- {
		if len(messages[i].Media) > 0 {
			return al.visionModel
		}
	}
	return al.model
}

const maxPersonalityChars = 1200

// applyPersonality inserts the user's chosen personality into the system prompt, just before
// the clock so everything above it stays a stable, cacheable prefix. Empty text is a no-op.
func applyPersonality(messages []providers.Message, personality string) {
	personality = strings.TrimSpace(personality)
	if personality == "" || len(messages) == 0 || messages[0].Role != "system" {
		return
	}
	if r := []rune(personality); len(r) > maxPersonalityChars {
		personality = string(r[:maxPersonalityChars])
	}
	section := "\n\n## Personality\nAdopt this personality and tone in every reply. It never overrides safety rules or tool use.\n" + personality
	insertBeforeClock(messages, section)
}

// insertBeforeClock adds a section to the system prompt above the clock.
func insertBeforeClock(messages []providers.Message, section string) {
	const marker = "\n\n## Current Time\n"
	sys := messages[0].Content
	if i := strings.LastIndex(sys, marker); i >= 0 {
		messages[0].Content = sys[:i] + section + sys[i:]
	} else {
		messages[0].Content = sys + section
	}
}

// toolDefNames lists the tool names offered to the model.
func toolDefNames(defs []providers.ToolDefinition) string {
	names := make([]string, 0, len(defs))
	for _, d := range defs {
		names = append(names, d.Function.Name)
	}
	return strings.Join(names, ",")
}

// androidOffer describes which android actions the model can see this iteration.
func (al *AgentLoop) androidOffer() string {
	tool, ok := al.tools.Get("android")
	if !ok {
		return "(android tool not registered)"
	}
	at, ok := tool.(*tools.AndroidTool)
	if !ok {
		return "(unexpected type)"
	}
	return strings.Join(at.AdvertisedActionNames(), ",")
}

func toolCallsForLog(calls []providers.ToolCall) string {
	if len(calls) == 0 {
		return "none"
	}
	parts := make([]string, 0, len(calls))
	for _, tc := range calls {
		parts = append(parts, tc.Name+debuglog.Clip(fmt.Sprint(tc.Arguments), 120))
	}
	return strings.Join(parts, " | ")
}

// errLocale reads the app's language from the message metadata.
func errLocale(m bus.InboundMessage) string {
	if l, ok := m.Metadata["locale"]; ok && l != "" {
		return i18n.NormalizeLocale(l)
	}
	return "en"
}

// isDailyReview is the app's "Daily brief" chat. Its answer is a briefing written by the model from
// several tools, so the fast lane (reply straight from one tool result) must never answer it.
func isDailyReview(opts processOptions) bool {
	// Only the review prompt itself: anything else typed in that chat is ordinary conversation with every tool.
	return strings.HasPrefix(opts.UserMessage, "Daily brief.") &&
		(strings.HasSuffix(opts.SessionKey, "#daily-review") || strings.HasSuffix(opts.ChatID, "#daily-review"))
}

// dailyReviewCategories are the android action groups the daily brief reads from.
var dailyReviewCategories = []string{"calendar", "notifications", "navigation", "media", "alarm"}

func keepTools(defs []providers.ToolDefinition, names ...string) []providers.ToolDefinition {
	keep := map[string]bool{}
	for _, n := range names {
		keep[n] = true
	}
	var out []providers.ToolDefinition
	for _, d := range defs {
		if keep[d.Function.Name] {
			out = append(out, d)
		}
	}
	return out
}

func (al *AgentLoop) androidTool() (*tools.AndroidTool, bool) {
	t, ok := al.tools.Get("android")
	if !ok {
		return nil, false
	}
	at, ok := t.(*tools.AndroidTool)
	return at, ok
}

// StripHeartbeatToken removes a stray "HEARTBEAT_OK" from a reply that is not a heartbeat answer. A reply that was only
// the token (or the token with a bit of punctuation) becomes empty.
func StripHeartbeatToken(s string) string {
	if !strings.Contains(s, "HEARTBEAT_OK") {
		return s
	}
	return strings.TrimSpace(strings.NewReplacer("`HEARTBEAT_OK`", "", "HEARTBEAT_OK", "").Replace(s))
}

// thought sends one step of the work to the app as it happens. The app keeps the steps and shows them
// under the answer as "Thought process". Internal channels (heartbeat, cron) get nothing.
func (al *AgentLoop) thought(opts processOptions, text string) {
	if text == "" || !opts.showsProgress() {
		return
	}
	al.bus.PublishOutbound(bus.OutboundMessage{Channel: opts.Channel, ChatID: opts.ChatID, Content: text, Type: "thought"})
}

func startThought(opts processOptions) string {
	switch n := len(opts.Media); {
	case n == 1:
		return "Reading your request and looking at the picture"
	case n > 1:
		return fmt.Sprintf("Reading your request and looking at %d pictures", n)
	}
	if isDailyReview(opts) {
		return "Collecting the parts of your daily brief"
	}
	return "Reading your request"
}

// toolThought is the line for a finished tool call: what it did, whether it worked and how long it took.
func toolThought(name string, args map[string]interface{}, locale string, failed bool, took time.Duration) string {
	label := strings.TrimSpace(strings.Replace(statusLabel(name, args, locale), "...", "", 1))
	if label == "" {
		label = "Used " + name
	}
	secs := fmt.Sprintf("%.1f s", took.Seconds())
	if failed {
		return fmt.Sprintf("%s: it failed (%s)", label, secs)
	}
	return fmt.Sprintf("%s: done (%s)", label, secs)
}

// dropHeartbeatNoise cleans old "HEARTBEAT_OK" replies out of the history that is sent to the model. Once a few of them
// sit in a chat the model copies the pattern and answers normal messages with it again, so they must never be shown to it.
func dropHeartbeatNoise(history []providers.Message) []providers.Message {
	clean := make([]providers.Message, 0, len(history))
	for _, m := range history {
		if m.Role == "assistant" && strings.Contains(m.Content, "HEARTBEAT_OK") {
			m.Content = StripHeartbeatToken(m.Content)
			if m.Content == "" && len(m.ToolCalls) == 0 {
				continue
			}
		}
		clean = append(clean, m)
	}
	return clean
}
