package translate

import (
	"context"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

type fake struct{ got []providers.Message }

func (f *fake) Chat(_ context.Context, m []providers.Message, _ []providers.ToolDefinition, _ string, _ map[string]interface{}) (*providers.LLMResponse, error) {
	f.got = m
	return &providers.LLMResponse{Content: "  shalom  "}, nil
}
func (f *fake) GetDefaultModel() string { return "m" }

func TestRunTrimsAndPrompts(t *testing.T) {
	f := &fake{}
	out, err := Run(context.Background(), f, "m", "hello", "auto", "Hebrew")
	if err != nil || out != "shalom" {
		t.Fatalf("out=%q err=%v", out, err)
	}
	if !strings.Contains(f.got[0].Content, "Hebrew") || !strings.Contains(f.got[0].Content, "detect") {
		t.Fatalf("prompt=%q", f.got[0].Content)
	}
}

func TestRunValidates(t *testing.T) {
	if _, err := Run(context.Background(), &fake{}, "m", "  ", "", "Hebrew"); err == nil {
		t.Fatal("empty text should fail")
	}
	if _, err := Run(context.Background(), &fake{}, "m", "hi", "", ""); err == nil {
		t.Fatal("missing target should fail")
	}
}
