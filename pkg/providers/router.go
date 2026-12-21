package providers

import (
	"context"
	"sync"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// Router is the LLMProvider the app uses. It keeps two completely separate sets of saved models:
// the general ones (chat, tools, everything written) and the vision ones, used only for turns that carry
// a picture. Each set has its own list, its own active model and its own auto-swap, and neither depends on the other.
// When no vision model is saved, pictures go to the general set (which still honours the old per-profile vision_model).
type Router struct {
	general *Manager
	mu      sync.RWMutex
	vision  *Manager
}

// NewRouter builds both sets from cfg.
func NewRouter(cfg *config.Config) (*Router, error) {
	g, err := NewManager(cfg)
	if err != nil {
		return nil, err
	}
	r := &Router{general: g}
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
	return r.reloadVision(cfg)
}

// --- the general set (what the chat shows and switches) ---

func (r *Router) Status() []ModelStatus       { return r.general.Status() }
func (r *Router) Next() (ModelStatus, error)  { return r.general.Next() }
func (r *Router) Skipped() []string           { return r.general.Skipped() }
func (r *Router) SetActive(name string) error { return r.general.SetActive(name) }
func (r *Router) GetDefaultModel() string     { return r.general.GetDefaultModel() }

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

// target is the manager for this turn and the model name to pass along.
func (r *Router) target(messages []Message, model string) (*Manager, string) {
	if v := r.visionManager(); v != nil && hasImage(messages) {
		return v, v.GetDefaultModel()
	}
	return r.general, model
}

func (r *Router) Chat(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}) (*LLMResponse, error) {
	m, mod := r.target(messages, model)
	return m.Chat(ctx, messages, tools, mod, options)
}

func (r *Router) ChatStream(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	m, mod := r.target(messages, model)
	return m.ChatStream(ctx, messages, tools, mod, options, onDelta)
}
