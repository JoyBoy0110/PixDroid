package tools

import (
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestDisabledCategoriesAppearInDescription(t *testing.T) {
	cfg := config.AndroidToolsConfig{}
	cfg.Calendar.Enabled = true
	tool := NewAndroidTool(cfg)
	off := DisabledCategories(cfg)
	if len(off) == 0 || !strings.Contains(tool.Description(), "contacts") || !strings.Contains(tool.Description(), "Preferences") {
		t.Fatalf("off=%v desc=%q", off, tool.Description())
	}
	for _, c := range off {
		if c == "calendar" {
			t.Fatal("calendar is enabled")
		}
	}
}

func TestReadScreenIsChatVisible(t *testing.T) {
	cfg := config.DefaultAndroidToolsConfig()
	tool := NewAndroidTool(cfg)
	tool.SetClientType("main")
	found := false
	for _, n := range tool.AdvertisedActionNames() {
		if n == "read_screen" {
			found = true
		}
		if n == "tap" {
			t.Fatal("tap must stay hidden in chat")
		}
	}
	if !found {
		t.Fatal("read_screen should be offered in chat")
	}
	if p, err := tool.validateAndBuildParams("read_screen", map[string]interface{}{"after_seconds": float64(3)}); err != nil || p["after_seconds"] != 3 {
		t.Fatalf("%v %v", p, err)
	}
	if _, err := tool.validateAndBuildParams("read_screen", map[string]interface{}{"after_seconds": float64(99)}); err == nil {
		t.Fatal("expected range error")
	}
}
