package providers

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func TestResolveModel(t *testing.T) {
	tests := []struct {
		name         string
		model        string
		baseURL      string
		wantProvider string
		wantModel    string
	}{
		{"openai native strips tag", "openai/gpt-4o", "", "openai", "gpt-4o"},
		{"openai explicit api.openai.com strips tag", "openai/gpt-4o", "https://api.openai.com/v1", "openai", "gpt-4o"},
		{"anthropic strips tag", "anthropic/claude-sonnet-4-6", "", "anthropic", "claude-sonnet-4-6"},
		{"claude alias", "claude/claude-sonnet-4-6", "", "anthropic", "claude-sonnet-4-6"},
		{"gemini strips tag", "gemini/gemini-3.1-flash", "", "gemini", "gemini-3.1-flash"},
		{"google alias", "google/gemini-3.1-flash", "", "gemini", "gemini-3.1-flash"},
		{"anthropic through proxy still strips", "anthropic/claude-sonnet-4-6", "https://proxy.example/v1", "anthropic", "claude-sonnet-4-6"},
		{"groq id with slash is sent as typed", "openai/gpt-oss-120b", "https://api.groq.com/openai/v1", "openai", "openai/gpt-oss-120b"},
		{"groq plain id", "llama-3.1-8b-instant", "https://api.groq.com/openai/v1", "openai", "llama-3.1-8b-instant"},
		{"openrouter id", "meta-llama/llama-3.3-70b-instruct", "https://openrouter.ai/api/v1", "openai", "meta-llama/llama-3.3-70b-instruct"},
		{"ollama local", "llama3", "http://127.0.0.1:11434/v1", "openai", "llama3"},
		{"no base url, no tag", "gpt-4o", "", "", "gpt-4o"},
		{"no base url, unknown tag", "groq/llama3", "", "", "groq/llama3"},
	}
	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			gotProvider, gotModel := resolveModel(tt.model, tt.baseURL)
			assert.Equal(t, tt.wantProvider, gotProvider)
			assert.Equal(t, tt.wantModel, gotModel)
		})
	}
}

func TestNewAnyLLMAdapter_UnknownProviderError(t *testing.T) {
	_, err := NewAnyLLMAdapter("groq/llama3", "key", "")
	require.Error(t, err)
	assert.Contains(t, err.Error(), "cannot determine provider")
}

// The model name that actually reaches the HTTP API is what matters.
func TestAdapterSendsExpectedModelName(t *testing.T) {
	tests := []struct {
		model string
		want  string
	}{
		{"openai/gpt-oss-120b", "openai/gpt-oss-120b"}, // custom endpoint: verbatim
		{"llama-3.1-8b-instant", "llama-3.1-8b-instant"},
	}
	for _, tt := range tests {
		t.Run(tt.model, func(t *testing.T) {
			var got string
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				body, _ := io.ReadAll(r.Body)
				var m map[string]interface{}
				_ = json.Unmarshal(body, &m)
				got, _ = m["model"].(string)
				w.Header().Set("Content-Type", "application/json")
				_, _ = w.Write([]byte(`{"id":"x","object":"chat.completion","created":1,"model":"m","choices":[{"index":0,"message":{"role":"assistant","content":"2"},"finish_reason":"stop"}]}`))
			}))
			defer srv.Close()

			a, err := NewAnyLLMAdapter(tt.model, "k", srv.URL)
			require.NoError(t, err)
			_, err = a.Chat(context.Background(), []Message{{Role: "user", Content: "1+1"}}, nil, tt.model, map[string]interface{}{})
			require.NoError(t, err)
			assert.Equal(t, tt.want, got)
		})
	}
}
