package main

import (
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"strings"
	"sync"
	"sync/atomic"
)

// mockLLM is a tiny OpenAI-compatible server. The runner sets the script for the scenario in
// flight; the first model call returns the scripted tool calls, the next returns the final text.
type mockLLM struct {
	srv   *http.Server
	Addr  string
	calls atomic.Int64

	mu     sync.Mutex
	step   *MockStep
	issued bool
}

func newMock() (*mockLLM, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return nil, err
	}
	m := &mockLLM{Addr: ln.Addr().String()}
	mux := http.NewServeMux()
	mux.HandleFunc("/v1/chat/completions", m.handle)
	m.srv = &http.Server{Handler: mux}
	go func() { _ = m.srv.Serve(ln) }()
	return m, nil
}

func (m *mockLLM) setScript(s *MockStep) {
	m.mu.Lock()
	m.step, m.issued = s, false
	m.mu.Unlock()
	m.calls.Store(0)
}

func (m *mockLLM) Close() { _ = m.srv.Close() }

func (m *mockLLM) handle(w http.ResponseWriter, r *http.Request) {
	m.calls.Add(1)
	var req struct {
		Stream bool `json:"stream"`
	}
	_ = json.NewDecoder(r.Body).Decode(&req)

	m.mu.Lock()
	step, issued := m.step, m.issued
	if step != nil && step.Fail != 0 && m.calls.Load() > int64(step.FailAfter) {
		m.mu.Unlock()
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(step.Fail)
		_, _ = fmt.Fprintf(w, `{"error":{"message":"mock failure %d","type":"rate_limit_exceeded","code":"rate_limit_exceeded"}}`, step.Fail)
		return
	}
	var calls []map[string]interface{}
	content := "mock reply"
	finish := "stop"
	if step != nil && len(step.ToolCalls) > 0 && !issued {
		for i, c := range step.ToolCalls {
			args, _ := json.Marshal(c.Args)
			calls = append(calls, map[string]interface{}{
				"id": fmt.Sprintf("call_%d", i+1), "type": "function",
				"function": map[string]interface{}{"name": c.Name, "arguments": string(args)},
			})
		}
		m.issued = true
		finish, content = "tool_calls", ""
	} else if step != nil && step.Final != "" {
		content = step.Final
	}
	m.mu.Unlock()

	if !req.Stream {
		msg := map[string]interface{}{"role": "assistant", "content": content}
		if len(calls) > 0 {
			msg["tool_calls"] = calls
		}
		w.Header().Set("Content-Type", "application/json")
		_ = json.NewEncoder(w).Encode(map[string]interface{}{
			"id": "mock", "object": "chat.completion", "created": 1, "model": "mock",
			"choices": []map[string]interface{}{{"index": 0, "message": msg, "finish_reason": finish}},
			"usage":   map[string]int{"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
		})
		return
	}

	w.Header().Set("Content-Type", "text/event-stream")
	send := func(delta map[string]interface{}, fin interface{}) {
		b, _ := json.Marshal(map[string]interface{}{
			"id": "mock", "object": "chat.completion.chunk", "created": 1, "model": "mock",
			"choices": []map[string]interface{}{{"index": 0, "delta": delta, "finish_reason": fin}},
		})
		_, _ = fmt.Fprintf(w, "data: %s\n\n", b)
	}
	if len(calls) > 0 {
		for i, c := range calls {
			fn := c["function"].(map[string]interface{})
			send(map[string]interface{}{"role": "assistant", "tool_calls": []map[string]interface{}{{
				"index": i, "id": c["id"], "type": "function",
				"function": map[string]interface{}{"name": fn["name"], "arguments": fn["arguments"]},
			}}}, nil)
		}
	} else {
		for _, part := range strings.SplitAfter(content, " ") {
			send(map[string]interface{}{"role": "assistant", "content": part}, nil)
		}
	}
	send(map[string]interface{}{}, finish)
	_, _ = fmt.Fprint(w, "data: [DONE]\n\n")
	if f, ok := w.(http.Flusher); ok {
		f.Flush()
	}
}
