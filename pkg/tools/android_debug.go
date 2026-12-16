package tools

import (
	"fmt"
	"sort"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// AdvertisedActionNames lists the actions the model is offered right now (after focus).
func (t *AndroidTool) AdvertisedActionNames() []string {
	acts := t.advertisedActions()
	names := make([]string, 0, len(acts))
	for _, a := range acts {
		names = append(names, a.Name)
	}
	return names
}

// DisabledCategories lists categories the user has switched off, so the model can say so
// instead of asking the user for data it could have looked up itself.
func DisabledCategories(cfg config.AndroidToolsConfig) []string {
	seen := map[string]bool{}
	var out []string
	for _, a := range allActions {
		if seen[a.Category] || a.Category == "ui" || a.Category == "intent" || a.Category == "app" {
			continue
		}
		seen[a.Category] = true
		if !isCategoryEnabled(cfg, a.Category) {
			out = append(out, a.Category)
		}
	}
	sort.Strings(out)
	return out
}

// DescribeAndroidConfig reports, per category, whether it is enabled and which actions
// are usable, so a missing capability is visible at a glance.
func DescribeAndroidConfig(cfg config.AndroidToolsConfig, clientType string) string {
	var b strings.Builder
	fmt.Fprintf(&b, "android tool enabled: %v\n", cfg.Enabled)
	byCat := map[string][]androidAction{}
	for _, a := range allActions {
		byCat[a.Category] = append(byCat[a.Category], a)
	}
	cats := make([]string, 0, len(byCat))
	for c := range byCat {
		cats = append(cats, c)
	}
	sort.Strings(cats)
	for _, c := range cats {
		on := isCategoryEnabled(cfg, c)
		state := "ON "
		if !on {
			state = "OFF"
		}
		var usable, off []string
		for _, a := range byCat[c] {
			switch {
			case clientType == "main" && a.UIOnly:
				off = append(off, a.Name+"(ui-only)")
			case !on || isActionDisabledByConfig(cfg, a.Name):
				off = append(off, a.Name)
			default:
				usable = append(usable, a.Name)
			}
		}
		fmt.Fprintf(&b, "[%s] %-14s usable: %s", state, c, strings.Join(usable, ", "))
		if len(off) > 0 && on {
			fmt.Fprintf(&b, "   disabled: %s", strings.Join(off, ", "))
		}
		b.WriteString("\n")
	}
	return b.String()
}
