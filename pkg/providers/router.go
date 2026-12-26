package providers

import (
	"context"
	"errors"
	"strings"
	"sync"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// Router is the LLMProvider the app uses. Chat and everything written goes to the saved models; turns
// with a picture go only to the ones marked Vision, tried from the top of the list.
type Router struct {
	general *Manager
	mu      sync.RWMutex
	seeing  *Manager // the models that read pictures
}

// NewRouter builds both from cfg.
func NewRouter(cfg *config.Config) (*Router, error) {
	g, err := NewManager(cfg)
	if err != nil {
		return nil, err
	}
	r := &Router{general: g}
	r.reloadSeeing(cfg)
	return r, nil
}

// seeingConfig is the general models that read pictures and have a key, shaped like a config.
func seeingConfig(cfg *config.Config) *config.Config {
	all := cfg.Models.Profiles
	if len(all) == 0 {
		all = []config.ModelProfile{cfg.LLMProfile()}
	}
	set := config.ModelsConfig{AutoSwap: cfg.Models.AutoSwap} // no Active: the list order decides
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

// Reload rebuilds both after the person edits the list.
func (r *Router) Reload(cfg *config.Config) error {
	if err := r.general.Reload(cfg); err != nil {
		return err
	}
	r.reloadSeeing(cfg)
	return nil
}

func (r *Router) Status() []ModelStatus       { return r.general.Status() }
func (r *Router) Next() (ModelStatus, error)  { return r.general.Next() }
func (r *Router) Skipped() []string           { return r.general.Skipped() }
func (r *Router) SetActive(name string) error { return r.general.SetActive(name) }
func (r *Router) GetDefaultModel() string     { return r.general.GetDefaultModel() }

// ErrNoVisionModel is returned for a picture when no model that reads pictures has a key.
var ErrNoVisionModel = errors.New("no vision model with an API key")

// target is the manager for this turn, the model name and the messages to pass along.
func (r *Router) target(messages []Message, model string) (*Manager, string, []Message, error) {
	if !hasImage(messages) {
		return r.general, model, messages, nil
	}
	r.mu.RLock()
	v := r.seeing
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
