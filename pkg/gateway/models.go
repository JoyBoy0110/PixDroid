package gateway

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// ModelController is what the gateway needs from the model manager.
type ModelController interface {
	Status() []providers.ModelStatus
	SetActive(name string) error
	Reload(cfg *config.Config) error
	Skipped() []string
}

// SetModels gives the gateway the model manager behind /api/models.
func (s *Server) SetModels(m ModelController) { s.models = m }

type modelProfileOut struct {
	Name           string `json:"name"`
	Model          string `json:"model"`
	BaseURL        string `json:"base_url"`
	VisionModel    string `json:"vision_model"`
	HasKey         bool   `json:"has_key"`
	Vision         bool   `json:"vision"`
	Disabled       bool   `json:"disabled"`
	Active         bool   `json:"active"`
	CoolingSeconds int    `json:"cooling_seconds"`
}

type modelsOut struct {
	Profiles []modelProfileOut `json:"profiles"`
	AutoSwap bool              `json:"auto_swap"`
	// Usable is how many saved models the running backend can really call; Skipped says why the rest cannot.
	Usable  int      `json:"usable"`
	Skipped []string `json:"skipped,omitempty"`
}

func (s *Server) modelsView() modelsOut {
	s.cfg.RLock()
	profiles := append([]config.ModelProfile(nil), s.cfg.Models.Profiles...)
	auto := s.cfg.Models.AutoSwap
	active := s.cfg.Models.Active
	s.cfg.RUnlock()

	cooling := map[string]int{}
	if s.models != nil {
		for _, st := range s.models.Status() {
			cooling[st.Name] = st.CoolingSeconds
			if st.Active {
				active = st.Name
			}
		}
	}
	out := modelsOut{Profiles: []modelProfileOut{}, AutoSwap: auto}
	if s.models != nil {
		out.Usable = len(s.models.Status())
		out.Skipped = s.models.Skipped()
	}
	for _, p := range profiles {
		out.Profiles = append(out.Profiles, modelProfileOut{
			Name: p.Name, Model: p.Model, BaseURL: p.BaseURL, VisionModel: p.VisionModel,
			HasKey: p.APIKey != "", Vision: p.Vision, Disabled: p.Disabled, Active: p.Name == active, CoolingSeconds: cooling[p.Name],
		})
	}
	return out
}

// GET /api/models → saved profiles (keys are never sent back), which is active, auto-swap.
func (s *Server) handleGetModels(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.modelsView())
}

type modelsIn struct {
	Profiles []config.ModelProfile `json:"profiles"`
	Active   string                `json:"active"`
	AutoSwap bool                  `json:"auto_swap"`
}

// PUT /api/models replaces the saved profiles. An empty api_key keeps the key already saved
// under the same name. No restart: the new list is live as soon as this returns.
func (s *Server) handlePutModels(w http.ResponseWriter, r *http.Request) {
	var in modelsIn
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 256<<10)).Decode(&in); err != nil {
		writeJSONError(w, http.StatusBadRequest, "invalid JSON")
		return
	}

	s.cfg.RLock()
	old := map[string]config.ModelProfile{}
	for _, p := range s.cfg.Models.Profiles {
		old[p.Name] = p
	}
	s.cfg.RUnlock()

	if msg := sanitizeProfiles(&in, old); msg != "" {
		writeJSONError(w, http.StatusBadRequest, msg)
		return
	}

	s.cfg.Lock()
	next := copyConfig(s.cfg)
	next.Models = config.ModelsConfig{Profiles: in.Profiles, Active: in.Active, AutoSwap: in.AutoSwap}
	mirrorActive(next)
	// Build the providers from the new settings before saving, so a bad entry is refused.
	var err error
	if s.models != nil {
		err = s.models.Reload(next)
		// A profile that cannot be built used to vanish silently; refuse it so the user sees why.
		if err == nil {
			if bad := s.models.Skipped(); len(bad) > 0 {
				err = fmt.Errorf("cannot use this model: %s", bad[0])
				_ = s.models.Reload(s.cfg)
			}
		}
	}
	if err == nil {
		err = config.SaveConfigLocked(s.configPath, next)
	}
	if err == nil {
		s.cfg.CopyFrom(next)
	}
	s.cfg.Unlock()
	if err != nil {
		writeJSONError(w, http.StatusBadRequest, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, s.modelsView())
}

// POST /api/models/activate {"name":"..."} switches the active model instantly.
func (s *Server) handleActivateModel(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in); err != nil || in.Name == "" {
		writeJSONError(w, http.StatusBadRequest, "name required")
		return
	}
	if s.models == nil {
		writeJSONError(w, http.StatusServiceUnavailable, "no LLM provider is configured")
		return
	}
	if err := s.models.SetActive(in.Name); err != nil {
		writeJSONError(w, http.StatusNotFound, err.Error())
		return
	}
	s.cfg.Lock()
	next := copyConfig(s.cfg)
	next.Models.Active = in.Name
	mirrorActive(next)
	err := config.SaveConfigLocked(s.configPath, next)
	if err == nil {
		s.cfg.CopyFrom(next)
	}
	s.cfg.Unlock()
	if err != nil {
		writeJSONError(w, http.StatusInternalServerError, "switched, but could not save: "+err.Error())
		return
	}
	writeJSON(w, http.StatusOK, s.modelsView())
}

// mirrorActive copies the active profile into llm.* so the plain LLM settings stay in step.
func mirrorActive(c *config.Config) {
	for _, p := range c.Models.Profiles {
		if p.Name == c.Models.Active {
			c.LLM.Model, c.LLM.APIKey, c.LLM.BaseURL, c.LLM.VisionModel = p.Model, p.APIKey, p.BaseURL, p.VisionModel
			return
		}
	}
}

func copyConfig(c *config.Config) *config.Config {
	n := &config.Config{}
	n.CopyFrom(c)
	return n
}

// sanitizeProfiles trims and checks a submitted list; an empty api_key keeps the key saved under the same name.
// It returns an error message, or "" when the list is fine. in.Active is repaired when it names nothing.
func sanitizeProfiles(in *modelsIn, old map[string]config.ModelProfile) string {
	seen := map[string]bool{}
	for i := range in.Profiles {
		p := &in.Profiles[i]
		p.Name = strings.TrimSpace(p.Name)
		p.Model = strings.TrimSpace(p.Model)
		p.BaseURL = strings.TrimSpace(p.BaseURL)
		p.VisionModel = strings.TrimSpace(p.VisionModel)
		if p.Name == "" || p.Model == "" {
			return "every model needs a name and a model"
		}
		if seen[p.Name] {
			return fmt.Sprintf("two models are named %q", p.Name)
		}
		seen[p.Name] = true
		was, known := old[p.Name]
		if p.APIKey == "" {
			p.APIKey = was.APIKey
		}
		// The screen does not send these.
		p.Provider, p.ProviderName, p.AccountID, p.KeyURL, p.Note = was.Provider, was.ProviderName, was.AccountID, was.KeyURL, was.Note
		if !known {
			p.Vision = p.Vision || config.KnownVision(p.Model)
		}
	}
	in.Active = enabledActive(in.Profiles, in.Active)
	return ""
}

// A 1x1 red PNG: small enough to cost nothing, real enough that a model without vision rejects it.
const testPicture = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="

// POST /api/models/test {"name":"..."} sends a tiny picture to that saved model and says whether it works.
func (s *Server) handleTestModel(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in); err != nil || in.Name == "" {
		writeJSONError(w, http.StatusBadRequest, "name required")
		return
	}
	s.cfg.RLock()
	var found *config.ModelProfile
	for _, p := range s.cfg.Models.Profiles {
		if p.Name == in.Name {
			p := p
			found = &p
		}
	}
	s.cfg.RUnlock()
	if found == nil {
		writeJSONError(w, http.StatusNotFound, "no such model")
		return
	}
	p, err := providers.NewAnyLLMAdapter(found.Model, found.APIKey, found.BaseURL)
	if err != nil {
		writeJSON(w, http.StatusOK, map[string]any{"ok": false, "message": providers.Reason(err)})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 30*time.Second)
	defer cancel()
	_, err = p.Chat(ctx, []providers.Message{{Role: "user", Content: "Reply with one word: the colour of this picture.", Media: []string{testPicture}}},
		nil, found.Model, map[string]interface{}{"max_tokens": 20})
	if err != nil {
		writeJSON(w, http.StatusOK, map[string]any{"ok": false, "message": providers.Reason(err)})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true, "message": "Works: it can read pictures."})
}
