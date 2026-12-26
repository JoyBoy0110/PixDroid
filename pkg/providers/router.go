package providers

import (
	"context"
	"errors"
	"strings"
	"sync"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// Router is the LLMProvider the app uses. It keeps two completely separate sets of saved models:
// the general ones (chat, tools, everything written) and the vision ones, used only for turns that carry
// a picture. Each set has its own list, its own active model and its own auto-swap, and neither depends on the other.
// When no vision model is saved, pictures go to the general models marked as vision (or with a vision_model).
type Router struct {
	general *Manager
	mu      sync.RWMutex
	vision  *Manager
	seeing  *Manager // the general models that read pictures, used when there is no vision set
}

// NewRouter builds both sets from cfg.
func NewRouter(cfg *config.Config) (*Router, error) {
	g, err := NewManager(cfg)
	if err != nil {
		return nil, err
	}
	r := &Router{general: g}
	r.reloadSeeing(cfg)
	r.reloadVision(cfg)
	return r, nil
}

// visionConfig is the vision set shaped like a config the Manager understands.
func visionConfig(cfg *config.Config) *config.Config {
	return &config.Config{
		LLM:    config.LLMConfig{RetrySlowAfter: cfg.LLM.RetrySlowAfter},
		Models: cfg.Vision,
	}
}

// seeingConfig is the general models that read pictures and have a key, shaped like a config.
func seeingConfig(cfg *config.Config) *config.Config {
	all := cfg.Models.Profiles
	if len(all) == 0 {
		all = []config.ModelProfile{cfg.LLMProfile()}
	}
	set := config.ModelsConfig{Active: cfg.Models.Active, AutoSwap: cfg.Models.AutoSwap}
	for _, p := range all {
		if p.VisionModel != "" {
			p.Model, p.VisionModel, p.Vision = p.VisionModel, "", true
		}
		if p.Vision && !p.Disabled && (p.APIKey != "" || strings.Contains(p.BaseURL, "localhost") || strings.Contains(p.BaseURL, "127.0.0.1")) {
			set.Profiles = append(set.Profiles, p)
		}
	}
	return &config.Config{LLM: config.LLMConfig{RetrySlowAfter: cfg.LLM.RetrySlowAfter}, Models: set}
}

func (r *Router) reloadSeeing(cfg *config.Config) {
	var m *Manager
	if c := seeingConfig(cfg); len(c.Models.Profiles) > 0 {
		if built, err := NewManager(c); err == nil {
			built.vision = true
			m = built
		}
	}
	r.mu.Lock()
	r.seeing = m
	r.mu.Unlock()
}

func (r *Router) reloadVision(cfg *config.Config) error {
	if len(cfg.Vision.Profiles) == 0 {
		r.mu.Lock()
		r.vision = nil
		r.mu.Unlock()
		return nil
	}
	m, err := NewManager(visionConfig(cfg))
	if m != nil {
		m.vision = true
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	if err != nil {
		r.vision = nil
		return err
	}
	r.vision = m
	return nil
}

func (r *Router) visionManager() *Manager {
	r.mu.RLock()
	defer r.mu.RUnlock()
	return r.vision
}

// Reload rebuilds both sets after the person edits them.
func (r *Router) Reload(cfg *config.Config) error {
	if err := r.general.Reload(cfg); err != nil {
		return err
	}
	r.reloadSeeing(cfg)
	return r.reloadVision(cfg)
}

// --- the general set (what the chat shows and switches) ---

func (r *Router) Status() []ModelStatus      { return r.general.Status() }
func (r *Router) Next() (ModelStatus, error) { return r.general.Next() }
func (r *Router) Skipped() []string          { return r.general.Skipped() }
func (r *Router) SetActive(name string) error {
	r.mu.RLock()
	if r.seeing != nil {
		_ = r.seeing.SetActive(name) // not every model reads pictures
	}
	r.mu.RUnlock()
	return r.general.SetActive(name)
}
func (r *Router) GetDefaultModel() string { return r.general.GetDefaultModel() }

// --- the vision set ---

// VisionStatus lists the saved vision models (empty when none is saved).
func (r *Router) VisionStatus() []ModelStatus {
	if v := r.visionManager(); v != nil {
		return v.Status()
	}
	return nil
}

func (r *Router) VisionSkipped() []string {
	if v := r.visionManager(); v != nil {
		return v.Skipped()
	}
	return nil
}

func (r *Router) VisionSetActive(name string) error {
	v := r.visionManager()
	if v == nil {
		return errNoVision
	}
	return v.SetActive(name)
}

// ReloadVision rebuilds only the vision set (used to check a new list before it is saved).
func (r *Router) ReloadVision(cfg *config.Config) error { return r.reloadVision(cfg) }

// ErrNoVisionModel is returned for a picture when no model that reads pictures has a key.
var ErrNoVisionModel = errors.New("no vision model with an API key")

// target is the manager for this turn, the model name and the messages to pass along.
func (r *Router) target(messages []Message, model string) (*Manager, string, []Message, error) {
	if !hasImage(messages) {
		return r.general, model, messages, nil
	}
	r.mu.RLock()
	v := r.vision
	if v == nil {
		v = r.seeing
	}
	r.mu.RUnlock()
	if v != nil {
		return v, v.GetDefaultModel(), messages, nil
	}
	for i := len(messages) - 1; i >= 0; i-- {
		if messages[i].Role == "user" {
			if len(messages[i].Media) > 0 {
				return nil, "", nil, ErrNoVisionModel
			}
			break
		}
	}
	// A text follow-up after a picture: answer it without the old picture.
	plain := append([]Message(nil), messages...)
	for i := range plain {
		plain[i].Media = nil
	}
	return r.general, model, plain, nil
}

func (r *Router) Chat(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}) (*LLMResponse, error) {
	m, mod, messages, err := r.target(messages, model)
	if err != nil {
		return nil, err
	}
	return m.Chat(ctx, messages, tools, mod, options)
}

func (r *Router) ChatStream(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	m, mod, messages, err := r.target(messages, model)
	if err != nil {
		return nil, err
	}
	return m.ChatStream(ctx, messages, tools, mod, options, onDelta)
}
