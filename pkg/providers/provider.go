package providers

import (
	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// CreateProvider is the single entry point for constructing an LLMProvider.
// When replacing the underlying LLM library, modify only this function
// and the adapter it delegates to (currently AnyLLMAdapter).
//
// It returns a *Router (a general *Manager plus a separate vision one): the saved model profiles with instant switching and automatic
// fallback. Every model inside it is wrapped by Guard (see guard.go) against slow calls.
func CreateProvider(cfg *config.Config) (LLMProvider, error) {
	m, err := NewRouter(cfg)
	if err != nil {
		return nil, err
	}
	return m, nil
}
