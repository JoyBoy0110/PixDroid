package gateway

import (
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

type fakeModels struct{ active string }

func (f *fakeModels) Status() []providers.ModelStatus {
	return []providers.ModelStatus{{Name: f.active, Active: true}}
}
func (f *fakeModels) SetActive(n string) error    { f.active = n; return nil }
func (f *fakeModels) Reload(*config.Config) error { return nil }

func TestModelsPutKeepsKeyAndMirrors(t *testing.T) {
	cfg := config.DefaultConfig()
	cfg.Models.Profiles = []config.ModelProfile{{Name: "fast", Model: "openai/x", APIKey: "secret", BaseURL: "https://e"}}
	s := NewServer(cfg, filepath.Join(t.TempDir(), "config.json"), nil)
	s.SetModels(&fakeModels{active: "fast"})

	body := `{"profiles":[{"name":"fast","model":"openai/y","api_key":"","base_url":"https://e"},{"name":"big","model":"anthropic/z","api_key":"k2"}],"active":"big","auto_swap":true}`
	rec := httptest.NewRecorder()
	s.handlePutModels(rec, httptest.NewRequest(http.MethodPut, "/api/models", strings.NewReader(body)))
	if rec.Code != 200 {
		t.Fatalf("code %d: %s", rec.Code, rec.Body)
	}
	if cfg.Models.Profiles[0].APIKey != "secret" {
		t.Fatal("empty api_key must keep the saved key")
	}
	if cfg.LLM.Model != "anthropic/z" || cfg.LLM.APIKey != "k2" {
		t.Fatalf("active profile not mirrored: %+v", cfg.LLM)
	}
	if strings.Contains(rec.Body.String(), "secret") || strings.Contains(rec.Body.String(), "k2") {
		t.Fatal("keys must never be returned")
	}
}

func TestModelsPutRejectsDuplicates(t *testing.T) {
	cfg := config.DefaultConfig()
	s := NewServer(cfg, filepath.Join(t.TempDir(), "config.json"), nil)
	body := `{"profiles":[{"name":"a","model":"m"},{"name":"a","model":"n"}]}`
	rec := httptest.NewRecorder()
	s.handlePutModels(rec, httptest.NewRequest(http.MethodPut, "/api/models", strings.NewReader(body)))
	if rec.Code != 400 {
		t.Fatalf("want 400, got %d", rec.Code)
	}
}
