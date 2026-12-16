package events

import (
	"strings"
	"testing"
	"time"
)

func TestParseAcceptsFencedJSON(t *testing.T) {
	e, err := Parse("```json\n{\"is_event\":true,\"title\":\"Concert\",\"start\":\"2026-12-20T20:00\",\"end\":\"\",\"location\":\"Tel Aviv\"}\n```")
	if err != nil || !e.IsEvent || e.Title != "Concert" || e.Location != "Tel Aviv" {
		t.Fatalf("%+v %v", e, err)
	}
}

func TestParseRejectsBadDateOrTitle(t *testing.T) {
	for _, in := range []string{
		`{"is_event":true,"title":"x","start":"tomorrow"}`,
		`{"is_event":true,"title":"","start":"2026-12-20T20:00"}`,
	} {
		e, err := Parse(in)
		if err != nil || e.IsEvent {
			t.Fatalf("%s -> %+v %v", in, e, err)
		}
	}
	if _, err := Parse("no json"); err == nil {
		t.Fatal("expected error")
	}
}

func TestPromptHasToday(t *testing.T) {
	p := Prompt(time.Date(2026, 12, 16, 12, 0, 0, 0, time.UTC))
	if !strings.Contains(p, "2026-12-16") || !strings.Contains(p, "Wednesday") {
		t.Fatal(p)
	}
}
