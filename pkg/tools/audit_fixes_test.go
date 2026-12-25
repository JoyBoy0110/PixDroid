package tools

import (
	"context"
	"strings"
	"testing"
)

type panicTool struct{ Tool }

func (panicTool) Name() string { return "boom" }
func (panicTool) Execute(context.Context, map[string]interface{}) *ToolResult {
	panic("x")
}

func TestToolPanicBecomesAnError(t *testing.T) {
	r := safeExecute(context.Background(), panicTool{}, nil)
	if !r.IsError || !strings.Contains(r.ForLLM, "crashed") {
		t.Fatalf("%+v", r)
	}
}

func TestToolResultsAreCapped(t *testing.T) {
	r := capResult(&ToolResult{ForLLM: strings.Repeat("a", maxResultRunes+500)})
	if len(r.ForLLM) > maxResultRunes+50 {
		t.Fatalf("len %d", len(r.ForLLM))
	}
}

func TestSearchLinksLoseTheTrackingSuffix(t *testing.T) {
	got := resultURL("//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa%3Fb%3D1&amp;rut=abc123")
	if got != "https://example.com/a?b=1" {
		t.Fatalf("got %q", got)
	}
}
