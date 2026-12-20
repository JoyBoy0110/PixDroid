package agent

import (
	"strings"
	"testing"
	"time"
)

func TestToolThoughtSaysWhatHappenedAndHowLong(t *testing.T) {
	ok := toolThought("web_search", map[string]interface{}{"query": "weather"}, "en", false, 1200*time.Millisecond)
	if !strings.Contains(ok, "done") || !strings.Contains(ok, "1.2 s") || strings.Contains(ok, "...") {
		t.Fatalf("unexpected: %q", ok)
	}
	bad := toolThought("web_search", nil, "en", true, 300*time.Millisecond)
	if !strings.Contains(bad, "failed") {
		t.Fatalf("unexpected: %q", bad)
	}
}

func TestStartThoughtMentionsPictures(t *testing.T) {
	if got := startThought(processOptions{Media: []string{"a.jpg"}}); !strings.Contains(got, "picture") {
		t.Fatalf("got %q", got)
	}
	if got := startThought(processOptions{}); got != "Reading your request" {
		t.Fatalf("got %q", got)
	}
}
