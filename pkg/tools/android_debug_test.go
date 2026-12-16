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
