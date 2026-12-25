package providers

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	anyllm "github.com/mozilla-ai/any-llm-go"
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

func sseServer(t *testing.T, events []string) *httptest.Server {
	t.Helper()
	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/event-stream")
		for _, e := range events {
			_, _ = w.Write([]byte("data: " + e + "\n\n"))
			if f, ok := w.(http.Flusher); ok {
				f.Flush()
			}
		}
		_, _ = w.Write([]byte("data: [DONE]\n\n"))
	}))
}

func TestChatStream_TextDeltas(t *testing.T) {
	srv := sseServer(t, []string{
		`{"id":"1","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{"role":"assistant","content":"Hel"}}]}`,
		`{"id":"1","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{"content":"lo"},"finish_reason":"stop"}]}`,
	})
	defer srv.Close()
	a, err := NewAnyLLMAdapter("llama-3.1-8b-instant", "k", srv.URL)
	require.NoError(t, err)

	var got []string
	resp, err := a.ChatStream(context.Background(), []Message{{Role: "user", Content: "hi"}}, nil, "m", map[string]interface{}{}, func(d string) { got = append(got, d) })
	require.NoError(t, err)
	assert.Equal(t, "Hello", resp.Content)
	assert.Equal(t, []string{"Hel", "lo"}, got)
	assert.Empty(t, resp.ToolCalls)
}

func TestChatStream_StitchesToolCallFragments(t *testing.T) {
	srv := sseServer(t, []string{
		`{"id":"1","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{"tool_calls":[{"id":"call_1","type":"function","function":{"name":"android","arguments":""}}]}}]}`,
		`{"id":"1","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{"tool_calls":[{"function":{"arguments":"{\"action\":"}}]}}]}`,
		`{"id":"1","object":"chat.completion.chunk","created":1,"model":"m","choices":[{"index":0,"delta":{"tool_calls":[{"function":{"arguments":"\"query_events\"}"}}]},"finish_reason":"tool_calls"}]}`,
	})
	defer srv.Close()
	a, err := NewAnyLLMAdapter("llama-3.1-8b-instant", "k", srv.URL)
	require.NoError(t, err)

	resp, err := a.ChatStream(context.Background(), []Message{{Role: "user", Content: "today?"}}, nil, "m", map[string]interface{}{}, nil)
	require.NoError(t, err)
	require.Len(t, resp.ToolCalls, 1)
	assert.Equal(t, "android", resp.ToolCalls[0].Name)
	assert.Equal(t, "query_events", resp.ToolCalls[0].Arguments["action"])
}

func TestResolveModelBareVendorNames(t *testing.T) {
	for model, want := range map[string]string{
		"gemini-4-hydrogen":     "gemini",
		"claude-sonnet-4-6":     "anthropic",
		"gemini/gemini-4-hydro": "gemini",
	} {
		got, _ := resolveModel(model, "")
		if got != want {
			t.Errorf("%s: got %q want %q", model, got, want)
		}
	}
	if got, _ := resolveModel("mystery-model", ""); got != "" {
		t.Errorf("unknown names must stay undetermined, got %q", got)
	}
}

// silentOnCancel closes its first stream on cancel without an error, as the gemini provider can.
type silentOnCancel struct {
	anyllm.Provider
	calls int
}

func (p *silentOnCancel) CompletionStream(ctx context.Context, _ anyllm.CompletionParams) (<-chan anyllm.ChatCompletionChunk, <-chan error) {
	p.calls++
	first := p.calls == 1
	chunks, errs := make(chan anyllm.ChatCompletionChunk, 1), make(chan error, 1)
	go func() {
		defer close(errs)
		defer close(chunks)
		if first {
			<-ctx.Done()
			return
		}
		chunks <- anyllm.ChatCompletionChunk{Choices: []anyllm.ChunkChoice{{
			Delta: anyllm.ChunkDelta{Content: "second"}, FinishReason: "stop"}}}
	}()
	return chunks, errs
}

func TestCancelledStreamIsAnErrorSoTheStallIsRetried(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	_, err := (&AnyLLMAdapter{provider: &silentOnCancel{}}).ChatStream(ctx, nil, nil, "m", nil, nil)
	require.ErrorIs(t, err, context.Canceled)

	g := Guard(&AnyLLMAdapter{provider: &silentOnCancel{}}, 20*time.Millisecond).(StreamingProvider)
	resp, err := g.ChatStream(context.Background(), nil, nil, "m", nil, func(string) {})
	require.NoError(t, err)
	assert.Equal(t, "second", resp.Content)
}

// repeatedID streams like the anthropic provider: every fragment carries the call's ID and everything so far.
type repeatedID struct{ anyllm.Provider }

func (repeatedID) CompletionStream(context.Context, anyllm.CompletionParams) (<-chan anyllm.ChatCompletionChunk, <-chan error) {
	chunks, errs := make(chan anyllm.ChatCompletionChunk, 2), make(chan error)
	for _, args := range []string{`{"city":`, `{"city":"Haifa"}`} {
		chunks <- anyllm.ChatCompletionChunk{Choices: []anyllm.ChunkChoice{{Delta: anyllm.ChunkDelta{ToolCalls: []anyllm.ToolCall{
			{ID: "t1", Function: anyllm.FunctionCall{Name: "weather", Arguments: args}}}}}}}
	}
	close(chunks)
	close(errs)
	return chunks, errs
}

func TestStreamedToolCallWithRepeatedIDIsOneCall(t *testing.T) {
	resp, err := (&AnyLLMAdapter{provider: repeatedID{}}).ChatStream(context.Background(), nil, nil, "m", nil, nil)
	require.NoError(t, err)
	require.Len(t, resp.ToolCalls, 1)
	assert.Equal(t, "Haifa", resp.ToolCalls[0].Arguments["city"])
}
