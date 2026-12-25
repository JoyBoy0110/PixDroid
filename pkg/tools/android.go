package tools

import (
	"context"
	"encoding/json"
	"fmt"
	"regexp"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/google/uuid"
)

// Long enough for actions that wait on the user (permission prompt, calendar picker).
const androidToolTimeout = 45 * time.Second

var (
	packageNameRe  = regexp.MustCompile(`^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)*$`)
	intentActionRe = regexp.MustCompile(`^[a-zA-Z][a-zA-Z0-9_.]*$`)
)

// SendCallbackWithType is like SendCallback but includes a message type field.
type SendCallbackWithType func(channel, chatID, content, msgType string) error

// toolRequest is the JSON payload sent to the Android device via WebSocket.
type toolRequest struct {
	RequestID string                 `json:"request_id"`
	Action    string                 `json:"action"`
	Params    map[string]interface{} `json:"params,omitempty"`
}

type AndroidTool struct {
	sendCallback SendCallbackWithType
	channel      string
	chatID       string
	clientType   string
	cfg          config.AndroidToolsConfig
	focus        map[string]bool
	blocked      Blocked
}

func NewAndroidTool(cfg config.AndroidToolsConfig) *AndroidTool {
	return &AndroidTool{cfg: cfg}
}

func (t *AndroidTool) Name() string { return "android" }

// SetClientType restricts available actions based on the connected client.
// "main" (chat mode) hides UI-interaction actions; other values allow all.
func (t *AndroidTool) SetClientType(ct string) {
	t.clientType = ct
}

func (t *AndroidTool) Description() string {
	d := buildDescription(t.advertisedActions())
	if off := DisabledCategories(t.cfg); len(off) > 0 {
		d += "Switched off by the user (no tools for these): " + strings.Join(off, ", ") +
			". If the task needs one of them, tell the user to enable it in Preferences → Tools; never ask for data you would have looked up with it.\n"
	}
	return d
}

func (t *AndroidTool) Parameters() map[string]interface{} {
	return buildParameters(t.advertisedActions())
}

func (t *AndroidTool) SetContext(channel, chatID string) {
	t.channel = channel
	t.chatID = chatID
}

func (t *AndroidTool) SetSendCallback(cb SendCallbackWithType) {
	t.sendCallback = cb
}

func (t *AndroidTool) Execute(ctx context.Context, args map[string]interface{}) *ToolResult {
	if t.sendCallback == nil {
		return ErrorResult("android tool: send callback not configured")
	}
	if channel, chatID := chatFrom(ctx, t.channel, t.chatID); channel == "" || chatID == "" {
		return ErrorResult("android tool: no active channel context")
	}

	action, _ := args["action"].(string)
	if action == "" {
		return ErrorResult("action is required")
	}

	if action == stepsAction { // valid lists are expanded before execution
		return ErrorResult(fmt.Sprintf("action=steps needs a \"steps\" list of 1 to %d objects, each with its own action; split longer tasks", maxSteps))
	}

	// Check if action is enabled (category + individual action filter)
	if !t.isActionEnabled(action) {
		return ErrorResult(fmt.Sprintf("unknown action: %s", action))
	}

	// Safety guard: reject UI actions from chat-mode clients
	if t.clientType == "main" && isUIAction(action) {
		return ErrorResult(fmt.Sprintf("unknown action: %s", action))
	}

	// The generic intent actions must not reach what the Communication switch turns off.
	if (action == "intent" || action == "broadcast") && callsOrMessages(args) &&
		(!t.cfg.Communication.Enabled || BlockedFrom(ctx)["communication"]) {
		return ErrorResult("Calls and messages are switched off. Tell the user to enable Communication in Preferences → Tools.")
	}

	params, err := t.validateAndBuildParams(action, args)
	if err != nil {
		return ErrorResult(err.Error())
	}

	return t.sendAndWait(ctx, action, params)
}

func (t *AndroidTool) validateAndBuildParams(action string, args map[string]interface{}) (map[string]interface{}, error) {
	params := make(map[string]interface{})

	switch action {
	case "search_apps":
		query, _ := args["query"].(string)
		if query == "" {
			return nil, fmt.Errorf("search_apps requires query")
		}
		params["query"] = query

	case "app_info", "launch_app":
		pkg, _ := args["package_name"].(string)
		if pkg == "" {
			return nil, fmt.Errorf("%s requires package_name", action)
		}
		if !packageNameRe.MatchString(pkg) {
			return nil, fmt.Errorf("invalid package_name: %s", pkg)
		}
		params["package_name"] = pkg

	case "screenshot":
		// No params needed

	case "read_screen":
		if v, ok := toFloat64(args["after_seconds"]); ok {
			n := int(v)
			if n < 0 || n > 10 {
				return nil, fmt.Errorf("read_screen: after_seconds must be 0-10")
			}
			params["after_seconds"] = n
		}

	case "get_ui_tree":
		// Start node selection: resource_id or bounds (mutually exclusive)
		hasResourceID := false
		hasBounds := false
		if rid, ok := args["resource_id"].(string); ok && rid != "" {
			params["resource_id"] = rid
			hasResourceID = true
			if idx, ok := toFloat64(args["index"]); ok {
				idxInt := int(idx)
				if idxInt < 0 {
					return nil, fmt.Errorf("get_ui_tree: index must be non-negative, got %d", idxInt)
				}
				params["index"] = idxInt
			}
		}
		if bx, bxOk := toFloat64(args["bounds_x"]); bxOk {
			if by, byOk := toFloat64(args["bounds_y"]); byOk {
				params["bounds_x"] = bx
				params["bounds_y"] = by
				hasBounds = true
			}
		}
		if hasResourceID && hasBounds {
			return nil, fmt.Errorf("get_ui_tree: cannot specify both resource_id and bounds_x/bounds_y")
		}
		if md, ok := toFloat64(args["max_depth"]); ok {
			params["max_depth"] = int(md)
		}
		if mn, ok := toFloat64(args["max_nodes"]); ok {
			mnInt := int(mn)
			if mnInt < 1 {
				return nil, fmt.Errorf("get_ui_tree: max_nodes must be at least 1, got %d", mnInt)
			}
			params["max_nodes"] = mnInt
		}

	case "tap":
		x, xOk := toFloat64(args["x"])
		y, yOk := toFloat64(args["y"])
		if !xOk || !yOk {
			return nil, fmt.Errorf("tap requires x and y coordinates")
		}
		params["x"] = x
		params["y"] = y

	case "swipe":
		x, xOk := toFloat64(args["x"])
		y, yOk := toFloat64(args["y"])
		x2, x2Ok := toFloat64(args["x2"])
		y2, y2Ok := toFloat64(args["y2"])
		if !xOk || !yOk || !x2Ok || !y2Ok {
			return nil, fmt.Errorf("swipe requires x, y, x2, y2 coordinates")
		}
		params["x"] = x
		params["y"] = y
		params["x2"] = x2
		params["y2"] = y2
		if dur, ok := toFloat64(args["duration_ms"]); ok {
			params["duration_ms"] = int(dur)
		}

	case "text":
		text, _ := args["text"].(string)
		if text == "" {
			return nil, fmt.Errorf("text action requires text parameter")
		}
		params["text"] = text

	case "keyevent":
		key, _ := args["key"].(string)
		if key == "" {
			return nil, fmt.Errorf("keyevent requires key parameter")
		}
		switch key {
		case "back", "home", "recents":
			// valid
		default:
			return nil, fmt.Errorf("invalid key: %s (must be back, home, or recents)", key)
		}
		params["key"] = key

	case "broadcast":
		intentAction, _ := args["intent_action"].(string)
		if intentAction == "" {
			return nil, fmt.Errorf("broadcast requires intent_action")
		}
		if !intentActionRe.MatchString(intentAction) {
			return nil, fmt.Errorf("invalid intent_action: %s", intentAction)
		}
		params["intent_action"] = intentAction
		if extras, ok := args["intent_extras"].(map[string]interface{}); ok {
			if err := validateIntentExtras(extras); err != nil {
				return nil, err
			}
			params["intent_extras"] = extras
		}

	case "intent":
		intentAction, _ := args["intent_action"].(string)
		if intentAction == "" {
			return nil, fmt.Errorf("intent requires intent_action")
		}
		if !intentActionRe.MatchString(intentAction) {
			return nil, fmt.Errorf("invalid intent_action: %s", intentAction)
		}
		params["intent_action"] = intentAction
		if data, ok := args["intent_data"].(string); ok && data != "" {
			params["intent_data"] = data
		}
		if pkg, ok := args["intent_package"].(string); ok && pkg != "" {
			if !packageNameRe.MatchString(pkg) {
				return nil, fmt.Errorf("invalid intent_package: %s", pkg)
			}
			params["intent_package"] = pkg
		}
		if mimeType, ok := args["intent_type"].(string); ok && mimeType != "" {
			params["intent_type"] = mimeType
		}
		if extras, ok := args["intent_extras"].(map[string]interface{}); ok {
			if err := validateIntentExtras(extras); err != nil {
				return nil, err
			}
			params["intent_extras"] = extras
		}

	default:
		if fn, ok := categoryValidators[action]; ok {
			params, err := fn(action, args)
			if err != nil {
				return nil, err
			}
			// Inject calendar_id from config for calendar actions
			if actionCategory(action) == "calendar" {
				if _, exists := params["calendar_id"]; !exists {
					if calID := t.cfg.Calendar.CalendarID; calID != "" {
						params["calendar_id"] = calID
					}
				}
			}
			return params, nil
		}
		return nil, fmt.Errorf("unknown action: %s", action)
	}

	return params, nil
}

// categoryValidators maps action names to their category-specific validation functions.
// Populated by init() in each android_*.go category file.
var categoryValidators = map[string]func(string, map[string]interface{}) (map[string]interface{}, error){}

// registerCategoryValidator registers a validation function for the given action names.
func registerCategoryValidator(fn func(string, map[string]interface{}) (map[string]interface{}, error), actions ...string) {
	for _, a := range actions {
		categoryValidators[a] = fn
	}
}

// isActionEnabled checks whether an action is allowed by the current config.
func (t *AndroidTool) isActionEnabled(action string) bool {
	cat := actionCategory(action)
	if !isCategoryEnabled(t.cfg, cat) {
		return false
	}
	return !isActionDisabledByConfig(t.cfg, action)
}

// callsOrMessages reports whether a raw intent would place a call or write a message.
func callsOrMessages(args map[string]interface{}) bool {
	intent, _ := args["intent_action"].(string)
	data, _ := args["intent_data"].(string)
	switch intent[strings.LastIndex(intent, ".")+1:] {
	case "CALL", "CALL_PRIVILEGED", "CALL_EMERGENCY", "DIAL", "SENDTO", "RESPOND_VIA_MESSAGE":
		return true
	}
	scheme, _, _ := strings.Cut(strings.ToLower(strings.TrimSpace(data)), ":")
	switch scheme {
	case "tel", "sms", "smsto", "mms", "mmsto", "mailto":
		return true
	}
	return false
}

// isUIAction returns true if the action is a UI-interaction action.
func isUIAction(action string) bool {
	return uiActionMap[action]
}

// toInt extracts an int from an interface{} (handles float64 and int from JSON).
func toInt(v interface{}) (int, bool) {
	switch n := v.(type) {
	case float64:
		return int(n), true
	case int:
		return n, true
	case int64:
		return int(n), true
	}
	return 0, false
}

// toString extracts an optional string from args, returning "" if absent.
func toString(v interface{}) string {
	s, _ := v.(string)
	return s
}

// toBool extracts a bool from an interface{}.
func toBool(v interface{}) (bool, bool) {
	b, ok := v.(bool)
	return b, ok
}

func (t *AndroidTool) sendAndWait(ctx context.Context, action string, params map[string]interface{}) *ToolResult {
	requestID := uuid.New().String()

	req := toolRequest{
		RequestID: requestID,
		Action:    action,
		Params:    params,
	}

	reqJSON, err := json.Marshal(req)
	if err != nil {
		return ErrorResult(fmt.Sprintf("failed to marshal tool request: %v", err))
	}

	channel, chatID := chatFrom(ctx, t.channel, t.chatID)

	// Register waiter before sending to avoid race
	respCh := DeviceResponseWaiter.Register(requestID)

	if err := t.sendCallback(channel, chatID, string(reqJSON), "tool_request"); err != nil {
		DeviceResponseWaiter.Cleanup(requestID)
		return ErrorResult(fmt.Sprintf("failed to send tool request: %v", err))
	}

	// Wait for response with timeout
	select {
	case content := <-respCh:
		// Check if the response indicates accessibility_required
		if strings.HasPrefix(content, "accessibility_required") {
			return &ToolResult{
				ForUser: "This feature needs the accessibility setting to be turned on",
				ForLLM:  "accessibility_required: The accessibility service is not enabled. The settings dialog has been shown to the user. Do not retry automatically - wait for the user to enable the service and try again.",
			}
		}
		// Screenshot returns base64 JPEG data — wrap as multimodal result
		if action == "screenshot" {
			return &ToolResult{
				ForLLM: "Screenshot captured.",
				Media:  []string{"data:image/jpeg;base64," + content},
				Silent: true,
			}
		}
		if ChangesSomething("android", map[string]interface{}{"action": action}) && deviceFailed(action, content) {
			return ErrorResult(content)
		}
		return SilentResult(content)
	case <-time.After(androidToolTimeout):
		DeviceResponseWaiter.Cleanup(requestID)
		return ErrorResult("android tool request timed out (45s). The phone may be waiting for the user (permission or selection dialog); do not retry immediately.")
	case <-ctx.Done():
		DeviceResponseWaiter.Cleanup(requestID)
		return ErrorResult("android tool request cancelled")
	}
}

// validateIntentExtras ensures all values in intent extras are primitive types
// (string, number, boolean). Nested maps and arrays are rejected.
func validateIntentExtras(extras map[string]interface{}) error {
	for k, v := range extras {
		switch v.(type) {
		case string, float64, int, int64, bool, nil:
			// allowed primitive types
		default:
			return fmt.Errorf("intent_extras key %q has unsupported type: only string, number, and boolean values are allowed", k)
		}
	}
	return nil
}

// toFloat64 extracts a float64 from an interface{} (handles both float64 and int from JSON).
func toFloat64(v interface{}) (float64, bool) {
	switch n := v.(type) {
	case float64:
		return n, true
	case int:
		return float64(n), true
	case int64:
		return float64(n), true
	}
	return 0, false
}
