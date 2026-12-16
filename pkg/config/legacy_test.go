package config

import (
	"os"
	"path/filepath"
	"testing"
)

func TestLegacyEnvAliases(t *testing.T) {
	t.Setenv("CLAWDROID_LLM_MODEL", "openai/old")
	t.Setenv("CLAWDROID_LLM_BASE_URL", "http://old")
	t.Setenv("PIXDROID_LLM_BASE_URL", "http://new")
	t.Setenv("PIXDROID_LLM_MODEL", "")
	os.Unsetenv("PIXDROID_LLM_MODEL")
	legacyEnvAliases()
	if got := os.Getenv("PIXDROID_LLM_MODEL"); got != "openai/old" {
		t.Fatalf("legacy var not aliased: %q", got)
	}
	if got := os.Getenv("PIXDROID_LLM_BASE_URL"); got != "http://new" {
		t.Fatalf("new var must win, got %q", got)
	}
}

func TestMigrateLegacyHome(t *testing.T) {
	home := t.TempDir()
	old := filepath.Join(home, ".clawdroid")
	if err := os.MkdirAll(old, 0o755); err != nil {
		t.Fatal(err)
	}
	os.WriteFile(filepath.Join(old, "config.json"), []byte("{}"), 0o644)
	MigrateLegacyHome(home)
	if _, err := os.Stat(filepath.Join(home, ".pixdroid", "config.json")); err != nil {
		t.Fatalf("config not migrated: %v", err)
	}
	// Existing new dir is never overwritten.
	os.MkdirAll(filepath.Join(home, ".clawdroid"), 0o755)
	MigrateLegacyHome(home)
	if _, err := os.Stat(filepath.Join(home, ".clawdroid")); err != nil {
		t.Fatal("old dir should stay when new exists")
	}
}
