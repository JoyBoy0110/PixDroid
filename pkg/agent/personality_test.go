package agent

import (
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

func TestApplyPersonalityKeepsClockLast(t *testing.T) {
	msgs := []providers.Message{{Role: "system", Content: "base\n\n## Current Time\n2026-12-16 08:00"}}
	applyPersonality(msgs, "Blunt and technical.")
	got := msgs[0].Content
	if !strings.Contains(got, "## Personality") || !strings.Contains(got, "Blunt and technical.") {
		t.Fatalf("personality missing: %q", got)
	}
	if strings.Index(got, "## Personality") > strings.Index(got, "## Current Time") {
		t.Fatal("personality must come before the clock to keep the prefix cacheable")
	}
}

func TestApplyPersonalityNoopAndLimit(t *testing.T) {
	msgs := []providers.Message{{Role: "system", Content: "base"}}
	applyPersonality(msgs, "   ")
	if msgs[0].Content != "base" {
		t.Fatal("blank personality must not change the prompt")
	}
	applyPersonality(msgs, strings.Repeat("x", 5000))
	if len(msgs[0].Content) > 1500 {
		t.Fatalf("personality should be capped, got %d chars", len(msgs[0].Content))
	}
}
