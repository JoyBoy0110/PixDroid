package tools

import (
	"context"
	"sort"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestClassifyAndroidCategories(t *testing.T) {
	cases := []struct {
		text string
		want string
	}{
		{"add a meeting today at 9:15", "calendar"},
		{"what do I have today?", "calendar"},
		{"תתקשר לאבא", "communication"},
		{"set a timer for ten minutes", "alarm"},
		{"navigate to the airport", "navigation"},
		{"summarize my notifications", "notifications"},
		{"play some music", "media"},
	}
	for _, c := range cases {
		got := ClassifyAndroidCategories(c.text)
		found := false
		for _, g := range got {
			if g == c.want {
				found = true
			}
		}
		if !found {
			t.Errorf("%q: want %s in %v", c.text, c.want, got)
		}
	}
	if got := ClassifyAndroidCategories("what is 1+1"); len(got) != 0 {
		t.Errorf("plain chat should classify to nothing, got %v", got)
	}
}

func TestAndroidFocusShrinksSchema(t *testing.T) {
	cfg := config.DefaultConfig().Tools.Android
	at := NewAndroidTool(cfg)
	at.SetClientType("main")
	full := len(at.Description())
	at.SetFocus([]string{"calendar"})
	focused := at.Description()
	if len(focused) >= full/2 {
		t.Fatalf("focused description should be much smaller: %d vs %d", len(focused), full)
	}
	if !strings.Contains(focused, "create_event") || strings.Contains(focused, "launch_app") {
		t.Fatalf("unexpected actions in focused description:\n%s", focused)
	}
	at.SetFocus(nil)
	if len(at.Description()) != full {
		t.Fatal("clearing focus must restore the full action set")
	}
}

func TestRegistryDefsAreDeterministic(t *testing.T) {
	r := NewToolRegistry()
	for _, n := range []string{"zeta", "alpha", "mid"} {
		r.Register(&stubTool{name: n})
	}
	for i := 0; i < 20; i++ {
		defs := r.ToProviderDefs()
		names := make([]string, len(defs))
		for j, d := range defs {
			names[j] = d.Function.Name
		}
		if !sort.StringsAreSorted(names) {
			t.Fatalf("defs not sorted: %v", names)
		}
	}
}

func TestOrderSensitiveActions(t *testing.T) {
	if !IsOrderSensitive("tap") || !IsOrderSensitive("launch_app") {
		t.Fatal("ui/app actions must be order sensitive")
	}
	if IsOrderSensitive("query_events") || IsOrderSensitive("read_notifications") {
		t.Fatal("read-only queries can run in parallel")
	}
}

type stubTool struct{ name string }

func (s *stubTool) Name() string        { return s.name }
func (s *stubTool) Description() string { return "stub " + s.name }
func (s *stubTool) Parameters() map[string]interface{} {
	return map[string]interface{}{"type": "object"}
}
func (s *stubTool) Execute(ctx context.Context, args map[string]interface{}) *ToolResult {
	return SilentResult("ok")
}

func TestNowPlayingIsRegisteredMediaAction(t *testing.T) {
	if got := ActionCategory("now_playing"); got != "media" {
		t.Fatalf("now_playing category = %q, want media", got)
	}
	if cats := ClassifyAndroidCategories("what song is playing right now?"); len(cats) == 0 {
		t.Fatal("expected a category for a now-playing question")
	}
	params, err := validateMediaParams("now_playing", map[string]interface{}{})
	if err != nil || len(params) != 0 {
		t.Fatalf("now_playing params = %v, err = %v", params, err)
	}
}

func TestCallingAlsoExposesContacts(t *testing.T) {
	for _, text := range []string{"Call \u05d9\u05d5\u05e1\u05e3", "call dad", "\u05ea\u05ea\u05e7\u05e9\u05e8 \u05dc\u05d0\u05d1\u05d0"} {
		cats := ClassifyAndroidCategories(text)
		have := map[string]bool{}
		for _, c := range cats {
			have[c] = true
		}
		if !have["communication"] || !have["contacts"] {
			t.Errorf("%q -> %v, want communication and contacts", text, cats)
		}
	}
}

func TestDescribeAndroidConfigShowsDisabledCategories(t *testing.T) {
	cfg := config.DefaultConfig().Tools.Android
	cfg.Communication.Enabled = false
	cfg.Contacts.Enabled = true
	out := DescribeAndroidConfig(cfg, "main")
	if !strings.Contains(out, "[OFF] communication") {
		t.Errorf("communication should be reported OFF:\n%s", out)
	}
	if !strings.Contains(out, "[ON ] contacts") || !strings.Contains(out, "search_contacts") {
		t.Errorf("contacts should be ON with search_contacts:\n%s", out)
	}
}
