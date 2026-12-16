package providers

import (
	"errors"
	"testing"
)

const groqErr = `[openai] invalid_request: POST "https://api.groq.com/openai/v1/chat/completions": 400 Bad Request {"message":"Tool call validation failed: attempted to call tool 'android<|channel|>analysis' which was not in request.tools","type":"invalid_request_error","code":"tool_use_failed","failed_generation":"{\"name\": \"android<|channel|>analysis\", \"arguments\": {\"action\":\"query_events\",\"start_time\":\"2026-12-17T00:00:00\"}}"}`

func tools(names ...string) []ToolDefinition {
	var out []ToolDefinition
	for _, n := range names {
		out = append(out, ToolDefinition{Type: "function", Function: ToolFunctionDefinition{Name: n}})
	}
	return out
}

func TestRecoverToolUseFailed(t *testing.T) {
	r, ok := recoverToolUseFailed(errors.New(groqErr), tools("android", "memory"))
	if !ok {
		t.Fatal("expected recovery")
	}
	c := r.ToolCalls[0]
	if c.Name != "android" || c.Arguments["action"] != "query_events" || c.Function.Name != "android" {
		t.Fatalf("bad call: %+v", c)
	}
}

func TestRecoverRejectsUnknownToolAndOtherErrors(t *testing.T) {
	if _, ok := recoverToolUseFailed(errors.New(groqErr), tools("memory")); ok {
		t.Fatal("unknown tool must not be recovered")
	}
	if _, ok := recoverToolUseFailed(errors.New("429 rate limited"), tools("android")); ok {
		t.Fatal("other errors must not be recovered")
	}
	if _, ok := recoverToolUseFailed(nil, tools("android")); ok {
		t.Fatal("nil error")
	}
}
