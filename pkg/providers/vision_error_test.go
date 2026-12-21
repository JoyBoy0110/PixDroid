package providers

import (
	"context"
	"errors"
	"strings"
	"testing"
	"time"
)

type brokenModel struct{ err error }

func (f brokenModel) Chat(context.Context, []Message, []ToolDefinition, string, map[string]interface{}) (*LLMResponse, error) {
	return nil, f.err
}
func (f brokenModel) GetDefaultModel() string { return "x" }

func TestVisionFailureNamesEveryModelAndWhy(t *testing.T) {
	m := &Manager{vision: true, auto: true, cool: map[string]time.Time{}}
	m.entries = []entry{
		{name: "Gemini", model: "g", p: brokenModel{errors.New(`[openai] model_not_found: POST ".../chat/completions": 404 Not Found`)}},
		{name: "Groq", model: "q", p: brokenModel{errors.New(`[openai] model_not_found: 404 Not Found The model qwen does not exist`)}},
	}
	_, err := m.Chat(context.Background(), []Message{{Role: "user", Content: "hi", Media: []string{"data:x"}}}, nil, "m", nil)
	var ve *VisionError
	if !errors.As(err, &ve) {
		t.Fatalf("want VisionError, got %v", err)
	}
	s := err.Error()
	if !strings.Contains(s, "Gemini – model not found (404)") || !strings.Contains(s, "Groq – model not found (404)") {
		t.Fatalf("unexpected: %s", s)
	}
}

func TestGeneralSetDoesNotWrapErrors(t *testing.T) {
	m := &Manager{cool: map[string]time.Time{}}
	m.entries = []entry{{name: "A", model: "a", p: brokenModel{errors.New("404 not found")}}}
	_, err := m.Chat(context.Background(), []Message{{Role: "user", Content: "hi"}}, nil, "m", nil)
	var ve *VisionError
	if errors.As(err, &ve) {
		t.Fatal("general set must keep its plain error")
	}
}
