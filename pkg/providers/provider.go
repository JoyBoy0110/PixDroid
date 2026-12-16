package providers

import (
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// CreateProvider is the single entry point for constructing an LLMProvider.
// When replacing the underlying LLM library, modify only this function
// and the adapter it delegates to (currently AnyLLMAdapter).
func CreateProvider(cfg *config.Config) (LLMProvider, error) {
	p, err := NewAnyLLMAdapter(cfg.LLM.Model, cfg.LLM.APIKey, cfg.LLM.BaseURL)
	if err != nil {
		return p, err
	}
	// Abandon and repeat a model call that stalls (see guard.go); 0 turns it off.
	return Guard(p, time.Duration(cfg.LLM.RetrySlowAfter)*time.Second), nil
}
