package gateway

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// VisionController is what the gateway needs for the separate vision models (the Router provides it).
type VisionController interface {
	VisionStatus() []providers.ModelStatus
	VisionSetActive(name string) error
	VisionSkipped() []string
	ReloadVision(cfg *config.Config) error
}

func (s *Server) vision() VisionController {
	v, _ := s.models.(VisionController)
	return v
}

func (s *Server) visionView() modelsOut {
	s.cfg.RLock()
	profiles := append([]config.ModelProfile(nil), s.cfg.Vision.Profiles...)
	auto := s.cfg.Vision.AutoSwap
	active := s.cfg.Vision.Active
	s.cfg.RUnlock()
	out := modelsOut{Profiles: []modelProfileOut{}, AutoSwap: auto}
	cooling := map[string]int{}
	if v := s.vision(); v != nil {
		st := v.VisionStatus()
		out.Usable = len(st)
		out.Skipped = v.VisionSkipped()
		for _, m := range st {
			cooling[m.Name] = m.CoolingSeconds
			if m.Active {
				active = m.Name
			}
		}
	}
	for _, p := range profiles {
		out.Profiles = append(out.Profiles, modelProfileOut{
			Name: p.Name, Model: p.Model, BaseURL: p.BaseURL,
			HasKey: p.APIKey != "", Vision: true, Active: p.Name == active, CoolingSeconds: cooling[p.Name],
		})
	}
	return out
}

// GET /api/vision-models → the saved vision models (keys are never sent back).
func (s *Server) handleGetVisionModels(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.visionView())
}

// PUT /api/vision-models replaces the saved vision models, independent of the general ones.
func (s *Server) handlePutVisionModels(w http.ResponseWriter, r *http.Request) {
	var in modelsIn
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 256<<10)).Decode(&in); err != nil {
		writeJSONError(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	s.cfg.RLock()
	old := map[string]config.ModelProfile{}
	for _, p := range s.cfg.Vision.Profiles {
		old[p.Name] = p
	}
	s.cfg.RUnlock()
	if msg := sanitizeProfiles(&in, old); msg != "" {
		writeJSONError(w, http.StatusBadRequest, msg)
		return
	}
	s.cfg.Lock()
	next := copyConfig(s.cfg)
	next.Vision = config.ModelsConfig{Profiles: in.Profiles, Active: in.Active, AutoSwap: in.AutoSwap}
	var err error
	if v := s.vision(); v != nil {
		err = v.ReloadVision(next)
		if err == nil && len(next.Vision.Profiles) > 0 {
			if bad := v.VisionSkipped(); len(bad) > 0 {
				err = fmt.Errorf("cannot use this model: %s", bad[0])
				_ = v.ReloadVision(s.cfg)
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
	writeJSON(w, http.StatusOK, s.visionView())
}

// POST /api/vision-models/activate {"name":"..."} switches the active vision model instantly.
func (s *Server) handleActivateVisionModel(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in); err != nil || in.Name == "" {
		writeJSONError(w, http.StatusBadRequest, "name required")
		return
	}
	v := s.vision()
	if v == nil {
		writeJSONError(w, http.StatusServiceUnavailable, "no LLM provider is configured")
		return
	}
	if err := v.VisionSetActive(in.Name); err != nil {
		writeJSONError(w, http.StatusNotFound, err.Error())
		return
	}
	s.cfg.Lock()
	next := copyConfig(s.cfg)
	next.Vision.Active = in.Name
	err := config.SaveConfigLocked(s.configPath, next)
	if err == nil {
		s.cfg.CopyFrom(next)
	}
	s.cfg.Unlock()
	if err != nil {
		writeJSONError(w, http.StatusInternalServerError, "switched, but could not save: "+err.Error())
		return
	}
	writeJSON(w, http.StatusOK, s.visionView())
}

// A 1x1 red PNG: small enough to cost nothing, real enough that a model without vision rejects it.
const testPicture = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg=="

// POST /api/vision-models/test {"name":"..."} sends a tiny picture to that saved vision model and says whether it works.
func (s *Server) handleTestVisionModel(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in); err != nil || in.Name == "" {
		writeJSONError(w, http.StatusBadRequest, "name required")
		return
	}
	s.cfg.RLock()
	var found *config.ModelProfile
	for _, p := range s.cfg.Vision.Profiles {
		if p.Name == in.Name {
			p := p
			found = &p
		}
	}
	s.cfg.RUnlock()
	if found == nil {
		writeJSONError(w, http.StatusNotFound, "no such vision model")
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
