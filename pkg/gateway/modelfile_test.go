package gateway

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func md(json string) string { return "# list\n\n```json\n" + json + "\n```\n" }

const sample = `{"version":1,"providers":[
 {"id":"gemini","name":"Gemini","apiKey":"fake-g","baseUrl":"","keyUrl":"","models":[{"id":"gemini-3.8-flash"},{"id":"gemini-x","enabled":false}]},
 {"id":"groq","name":"Groq","apiKey":"","baseUrl":"","keyUrl":"","models":[{"id":"m"}]},
 {"id":"cloudflare","name":"Cloudflare","apiKey":"fake-c","baseUrl":"","keyUrl":"","models":[{"id":"@cf/m"}]},
 {"id":"cloudflare","name":"CF2","apiKey":"fake-c","accountId":"acc","baseUrl":"","keyUrl":"","models":[{"id":"@cf/m"}]}]}`

func TestImportModelFile(t *testing.T) {
	f, err := parseModelFile(md(sample))
	if err != nil {
		t.Fatal(err)
	}
	old := []config.ModelProfile{{Name: "keep", Model: "openai/x", APIKey: "fake-o"}}
	g, _, rep := mergeModelFile(f, old, nil)
	byID := map[string]config.ModelProfile{}
	for _, p := range g {
		byID[config.ModelID(p.Model, p.BaseURL)] = p
	}
	if g[0].Name != "keep" || len(g) != 5 {
		t.Fatalf("want the old one, two gemini, the missing vision gemini and cloudflare: %v", rep)
	}
	if !byID["gemini-3.8-flash"].Vision || byID["gemini-x"].Vision || !byID["gemini-x"].Disabled || !byID["gemini-3.5-flash-lite"].Vision {
		t.Fatalf("vision/enabled defaults wrong: %+v", g)
	}
	if !strings.Contains(byID["@cf/m"].BaseURL, "/accounts/acc/") || len(rep.Skipped) != 2 {
		t.Fatalf("cloudflare or skips: %+v %v", byID["@cf/m"], rep.Skipped)
	}
	// Importing again adds nothing.
	again, _, rep := mergeModelFile(f, g, nil)
	if len(again) != len(g) || len(rep.Added)+len(rep.Updated) != 0 {
		t.Fatalf("not idempotent: %+v", rep)
	}
}

func TestExportThenImportRoundTrips(t *testing.T) {
	list := []config.ModelProfile{
		{Name: "a", Model: "gemini/g1", APIKey: "fake-1", Vision: true},
		{Name: "b", Model: "openai/gpt-oss", APIKey: "fake-2", BaseURL: "https://api.groq.com/openai/v1"},
		{Name: "c", Model: "m", APIKey: "fake-3", BaseURL: "https://my.host/v1", Disabled: true},
	}
	out, err := exportModels(list, nil, true)
	if err != nil {
		t.Fatal(err)
	}
	f, err := parseModelFile(out)
	if err != nil {
		t.Fatal(err)
	}
	g, _, rep := mergeModelFile(f, list, nil)
	// Only the two vision defaults of the Gemini key are new.
	if len(rep.Updated) != 0 || len(g) != 5 {
		t.Fatalf("%+v", rep)
	}
	if bare, _ := exportModels(list, nil, false); strings.Contains(bare, "fake-") {
		t.Fatal("keys exported with the switch off")
	}
}

func TestBadModelFileChangesNothing(t *testing.T) {
	path := filepath.Join(t.TempDir(), "config.json")
	s := NewServer(config.DefaultConfig(), path, nil)
	for _, bad := range []string{"hello", md(`{`), md(`{"version":2,"providers":[]}`), md(`{"version":1,"providers":[{"id":"x","apiKey":"k","models":[{}]}]}`)} {
		body := `{"apply":true,"markdown":` + quote(bad) + `}`
		rec := httptest.NewRecorder()
		s.handleImportModels(rec, httptest.NewRequest(http.MethodPost, "/", strings.NewReader(body)))
		if rec.Code != 400 {
			t.Fatalf("%q: code %d", bad, rec.Code)
		}
	}
	if _, err := os.Stat(path); err == nil {
		t.Fatal("a bad file must not save anything")
	}
}

func quote(s string) string {
	b, _ := json.Marshal(s)
	return string(b)
}

func TestSavingFromTheScreenKeepsServiceDetails(t *testing.T) {
	old := map[string]config.ModelProfile{"a": {Name: "a", Model: "m", APIKey: "fake", Provider: "zai", AccountID: "acc"}}
	in := modelsIn{Profiles: []config.ModelProfile{{Name: "a", Model: "m", Disabled: true}, {Name: "b", Model: "gemini/g"}}, Active: "a"}
	if msg := sanitizeProfiles(&in, old); msg != "" {
		t.Fatal(msg)
	}
	a, b := in.Profiles[0], in.Profiles[1]
	if a.Provider != "zai" || a.AccountID != "acc" || a.APIKey != "fake" || !b.Vision || in.Active != "b" {
		t.Fatalf("%+v %+v active=%s", a, b, in.Active)
	}
}
