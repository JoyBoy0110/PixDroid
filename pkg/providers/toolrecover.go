package providers

import (
	"encoding/json"
	"fmt"
	"strings"
	"time"
)

// recoverToolUseFailed rescues a Groq-style 400 "tool_use_failed". Some open models (gpt-oss) leak
// their internal channel markers into the tool name ("android<|channel|>analysis"), so the API
// rejects the call although the model's intent is clear. The rejected call comes back in
// "failed_generation": clean the name, and if it is one of the offered tools, return it as a normal
// tool call so the turn continues instead of failing.
func recoverToolUseFailed(err error, tools []ToolDefinition) (*LLMResponse, bool) {
	if err == nil || len(tools) == 0 {
		return nil, false
	}
	msg := err.Error()
	if !strings.Contains(msg, "tool_use_failed") {
		return nil, false
	}
	start := strings.Index(msg, `{"`)
	if start < 0 {
		return nil, false
	}
	var body struct {
		FailedGeneration string `json:"failed_generation"`
		Error            struct {
			FailedGeneration string `json:"failed_generation"`
		} `json:"error"`
	}
	if json.Unmarshal([]byte(msg[start:]), &body) != nil {
		return nil, false
	}
	gen := body.FailedGeneration
	if gen == "" {
		gen = body.Error.FailedGeneration
	}
	var call struct {
		Name      string                 `json:"name"`
		Arguments map[string]interface{} `json:"arguments"`
	}
	if json.Unmarshal([]byte(gen), &call) != nil {
		return nil, false
	}
	name := call.Name
	if i := strings.Index(name, "<|"); i >= 0 {
		name = name[:i]
	}
	name = strings.TrimSpace(name)
	known := false
	for _, t := range tools {
		if t.Function.Name == name {
			known = true
			break
		}
	}
	if !known {
		return nil, false
	}
	if call.Arguments == nil {
		call.Arguments = map[string]interface{}{}
	}
	raw, _ := json.Marshal(call.Arguments)
	return &LLMResponse{
		FinishReason: "tool_calls",
		ToolCalls: []ToolCall{{
			ID:        fmt.Sprintf("recovered_%d", time.Now().UnixNano()),
			Type:      "function",
			Name:      name,
			Arguments: call.Arguments,
			Function:  &FunctionCall{Name: name, Arguments: string(raw)},
		}},
	}, true
}
