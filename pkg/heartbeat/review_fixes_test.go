package heartbeat

import (
	"os"
	"path/filepath"
	"testing"
)

func TestEmptyHeartbeatTemplateCallsNoModel(t *testing.T) {
	dir := t.TempDir()
	hs := &HeartbeatService{dataDir: dir}
	hs.createDefaultHeartbeatTemplate()
	if p := hs.buildPrompt(); p != "" {
		t.Fatalf("empty template built a prompt: %q", p)
	}
	path := filepath.Join(dir, "HEARTBEAT.md")
	data, _ := os.ReadFile(path)
	_ = os.WriteFile(path, append(data, []byte("- check the mail\n")...), 0o644)
	if hs.buildPrompt() == "" {
		t.Fatal("a real task was skipped")
	}
}
