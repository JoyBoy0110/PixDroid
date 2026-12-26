package config

import (
	"fmt"
	"net/url"
	"strings"
)

// Service is an AI service the model list knows by name.
type Service struct {
	ID, Name, Host, BaseURL, KeyURL string
}

// Services known by their address. Gemini and Anthropic work with a blank base URL.
var Services = []Service{
	{"gemini", "Gemini", "generativelanguage.googleapis.com", "", "https://aistudio.google.com/apikey"},
	{"anthropic", "Anthropic (Claude)", "api.anthropic.com", "", "https://console.anthropic.com/settings/keys"},
	{"openai", "OpenAI", "api.openai.com", "", "https://platform.openai.com/api-keys"},
	{"openrouter", "OpenRouter", "openrouter.ai", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys"},
	{"zai", "Z.ai", "api.z.ai", "https://api.z.ai/api/paas/v4", "https://z.ai/manage-apikey/apikey-list"},
	{"groq", "Groq", "api.groq.com", "https://api.groq.com/openai/v1", "https://console.groq.com/keys"},
	{"cerebras", "Cerebras", "api.cerebras.ai", "https://api.cerebras.ai/v1", "https://cloud.cerebras.ai"},
	{"mistral", "Mistral", "api.mistral.ai", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys"},
	{"github", "GitHub Models", "models.github.ai", "https://models.github.ai/inference", "https://github.com/settings/personal-access-tokens"},
	{"cloudflare", "Cloudflare", "api.cloudflare.com", "https://api.cloudflare.com/client/v4/accounts/{accountId}/ai/v1", "https://dash.cloudflare.com/profile/api-tokens"},
}

// visionDefaults are the picture models every keyed account of these services should have.
var visionDefaults = []struct{ service, model string }{
	{"gemini", "gemini-3.8-flash"},
	{"gemini", "gemini-3.5-flash-lite"},
	{"openrouter", "google/gemma-4-31b-it:free"},
	{"openrouter", "nvidia/nemotron-3.5-super-vl:free"},
	{"zai", "glm-4.6v-flash"},
}

// ServiceByID returns the known service called id.
func ServiceByID(id string) (Service, bool) {
	id = strings.ToLower(id)
	switch id {
	case "google":
		id = "gemini"
	case "claude":
		id = "anthropic"
	}
	for _, s := range Services {
		if s.ID == id {
			return s, true
		}
	}
	return Service{}, false
}

func host(baseURL string) string {
	u, err := url.Parse(baseURL)
	if err != nil {
		return ""
	}
	return strings.ToLower(u.Hostname())
}

// ModelID is the model name without the tag that only picks the client ("gemini/x" → "x").
func ModelID(model, baseURL string) string {
	tag, rest, ok := strings.Cut(model, "/")
	if ok {
		switch tag {
		case "gemini", "google", "anthropic", "claude":
			return rest
		case "openai":
			if baseURL == "" || host(baseURL) == "api.openai.com" {
				return rest
			}
		}
	}
	return model
}

// ProviderID names the service a saved model belongs to.
func ProviderID(p ModelProfile) string {
	h := host(p.BaseURL)
	for _, s := range Services {
		if h == s.Host {
			return s.ID
		}
	}
	if p.Provider != "" {
		return p.Provider
	}
	if h != "" {
		return h
	}
	tag, _, _ := strings.Cut(strings.ToLower(p.Model), "/")
	if s, ok := ServiceByID(tag); ok {
		return s.ID
	}
	switch {
	case strings.HasPrefix(tag, "gemini"):
		return "gemini"
	case strings.HasPrefix(tag, "claude"):
		return "anthropic"
	}
	return "openai"
}

// ListedVision reports whether id is one of the named vision models.
func ListedVision(id string) bool {
	for _, d := range visionDefaults {
		if d.model == id {
			return true
		}
	}
	return false
}

// KnownVision guesses whether a model the owner saved by hand reads pictures. The Vision switch overrides it.
func KnownVision(model string) bool {
	m := strings.ToLower(model)
	for _, k := range []string{"gemini", "claude", "gpt-4o", "gpt-4.1", "gpt-5", "gemma-4", "-vl", "vision", "4.6v", "pixtral", "openrouter/free", "qwen3.8-27b"} {
		if strings.Contains(m, k) {
			return true
		}
	}
	return false
}

// UniqueName returns base (cut to 40 characters), numbered when a model in list already has it.
func UniqueName(base string, list []ModelProfile) string {
	if r := []rune(base); len(r) > 40 {
		base = string(r[:40])
	}
	taken := map[string]bool{}
	for _, p := range list {
		taken[p.Name] = true
	}
	name := base
	for i := 2; taken[name]; i++ {
		name = fmt.Sprintf("%s %d", base, i)
	}
	return name
}

// AddVisionDefaults returns list with the missing vision models of each keyed Gemini, OpenRouter
// and Z.ai account appended.
func AddVisionDefaults(list []ModelProfile) []ModelProfile {
	out := append([]ModelProfile(nil), list...)
	for _, d := range visionDefaults {
		var from *ModelProfile
		have := false
		for i := range out {
			p := &out[i]
			if ProviderID(*p) != d.service {
				continue
			}
			if ModelID(p.Model, p.BaseURL) == d.model {
				have = true
				p.Vision = true
			}
			if from == nil && p.APIKey != "" {
				from = p
			}
		}
		if have || from == nil {
			continue
		}
		model := d.model
		if from.BaseURL == "" {
			model = d.service + "/" + model
		}
		out = append(out, ModelProfile{
			Name: UniqueName(d.model, out), Model: model, APIKey: from.APIKey, BaseURL: from.BaseURL, Vision: true,
			Provider: from.Provider, ProviderName: from.ProviderName, AccountID: from.AccountID, KeyURL: from.KeyURL, Note: from.Note,
		})
	}
	return out
}

// LLMProfile is the plain llm.* setting written as a saved model.
func (c *Config) LLMProfile() ModelProfile {
	return ModelProfile{
		Name: "Default", Model: c.LLM.Model, APIKey: c.LLM.APIKey, BaseURL: c.LLM.BaseURL,
		VisionModel: c.LLM.VisionModel, Vision: KnownVision(c.LLM.Model),
	}
}
