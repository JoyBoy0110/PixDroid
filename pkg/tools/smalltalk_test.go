package tools

import "testing"

func TestSmallTalkDropsOptionalTools(t *testing.T) {
	if out := UnwantedTools([]string{"hello"}, nil, nil); !out["send_email"] || !out["track_packages"] {
		t.Fatalf("got %v", out)
	}
	if out := UnwantedTools([]string{"tell me something about the roman empire"}, nil, nil); out != nil {
		t.Fatalf("an unclear request lost tools: %v", out)
	}
}
