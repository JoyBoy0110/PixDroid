package providers

import (
	"context"
	"errors"
	"testing"
	"time"
)

type fakeLLM struct {
	name  string
	err   error
	calls int
	out   string
	empty bool
}

func (f *fakeLLM) Chat(ctx context.Context, m []Message, t []ToolDefinition, model string, o map[string]interface{}) (*LLMResponse, error) {
	f.calls++
	if f.err != nil {
		return nil, f.err
	}
	if f.empty {
		return &LLMResponse{FinishReason: "stop"}, nil
	}
	return &LLMResponse{Content: f.name}, nil
}
func (f *fakeLLM) GetDefaultModel() string { return f.name }
func (f *fakeLLM) ChatStream(ctx context.Context, m []Message, t []ToolDefinition, model string, o map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	f.calls++
	if f.out != "" {
		onDelta(f.out)
	}
	if f.err != nil {
		return nil, f.err
	}
	if f.empty {
		return &LLMResponse{FinishReason: "stop"}, nil
	}
	onDelta(f.name)
	return &LLMResponse{Content: f.name}, nil
}

func newTestManager(auto bool, fs ...*fakeLLM) *Manager {
	m := &Manager{cool: map[string]time.Time{}, auto: auto}
	for _, f := range fs {
		m.entries = append(m.entries, entry{name: f.name, model: f.name, p: f})
	}
	return m
}

func TestManagerSwapsOnRateLimit(t *testing.T) {
	a := &fakeLLM{name: "a", err: errors.New("HTTP 429 rate limit")}
	b := &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	resp, err := m.Chat(context.Background(), nil, nil, "", nil)
	if err != nil || resp.Content != "b" {
		t.Fatalf("want b, got %v %v", resp, err)
	}
	// a is cooling down: the next call goes straight to b.
	if _, err := m.Chat(context.Background(), nil, nil, "", nil); err != nil || a.calls != 1 {
		t.Fatalf("a should be skipped, calls=%d err=%v", a.calls, err)
	}
	st := m.Status()
	if st[0].CoolingSeconds == 0 || !st[0].Active {
		t.Fatalf("status = %+v", st)
	}
}

func TestManagerNoSwapWhenOff(t *testing.T) {
	a := &fakeLLM{name: "a", err: errors.New("503 unavailable")}
	b := &fakeLLM{name: "b"}
	m := newTestManager(false, a, b)
	if _, err := m.Chat(context.Background(), nil, nil, "", nil); err == nil || b.calls != 0 {
		t.Fatalf("auto-swap off must not use b (err=%v calls=%d)", err, b.calls)
	}
}

func TestManagerKeepsRequestErrors(t *testing.T) {
	a := &fakeLLM{name: "a", err: errors.New("invalid request: prompt too long")}
	b := &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	if _, err := m.Chat(context.Background(), nil, nil, "", nil); err == nil || b.calls != 0 {
		t.Fatalf("request errors must not swap (err=%v)", err)
	}
}

func TestManagerStreamNoSwapAfterOutput(t *testing.T) {
	a := &fakeLLM{name: "a", out: "partial", err: errors.New("connection reset by peer")}
	b := &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	var got string
	_, err := m.ChatStream(context.Background(), nil, nil, "", nil, func(d string) { got += d })
	if err == nil || b.calls != 0 || got != "partial" {
		t.Fatalf("must not swap after output: err=%v got=%q", err, got)
	}
}

func TestManagerStreamSwapsBeforeOutput(t *testing.T) {
	a := &fakeLLM{name: "a", err: errors.New("model_not_found")}
	b := &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	var got string
	resp, err := m.ChatStream(context.Background(), nil, nil, "", nil, func(d string) { got += d })
	if err != nil || resp.Content != "b" || got != "b" {
		t.Fatalf("resp=%v err=%v got=%q", resp, err, got)
	}
}

func TestManagerSetActive(t *testing.T) {
	a, b := &fakeLLM{name: "a"}, &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	if err := m.SetActive("b"); err != nil {
		t.Fatal(err)
	}
	if r, _ := m.Chat(context.Background(), nil, nil, "", nil); r.Content != "b" {
		t.Fatalf("active should be b, got %s", r.Content)
	}
	if err := m.SetActive("zzz"); err == nil {
		t.Fatal("unknown name must fail")
	}
}

func TestSwappableThoughtSignature(t *testing.T) {
	err := errors.New("[gemini] provider_error: Error 400, Message: Function call is missing a thought_signature in functionCall parts")
	if !swappable(err) {
		t.Fatal("thought_signature errors should swap to the next model")
	}
}

func TestEmptyReplyFallsThroughToTheNextModel(t *testing.T) {
	a := &fakeLLM{name: "a", empty: true}
	b := &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	resp, err := m.Chat(context.Background(), nil, nil, "", nil)
	if err != nil || resp.Content != "b" {
		t.Fatalf("Chat: want b, got %v %v", resp, err)
	}
	a2, b2 := &fakeLLM{name: "a", empty: true}, &fakeLLM{name: "b"}
	m2 := newTestManager(true, a2, b2)
	resp, err = m2.ChatStream(context.Background(), nil, nil, "", nil, func(string) {})
	if err != nil || resp.Content != "b" {
		t.Fatalf("ChatStream: want b, got %v %v", resp, err)
	}
	// The last model's empty answer is returned as it is: there is nothing left to try.
	only := newTestManager(true, &fakeLLM{name: "x", empty: true})
	if resp, err = only.Chat(context.Background(), nil, nil, "", nil); err != nil || resp.Content != "" {
		t.Fatalf("single model: %v %v", resp, err)
	}
}

func TestTooLargeSwapsWithoutCooldown(t *testing.T) {
	a := &fakeLLM{name: "a", err: errors.New("413 Request too large for model on tokens per minute")}
	b := &fakeLLM{name: "b"}
	m := newTestManager(true, a, b)
	for i := 1; i <= 2; i++ {
		resp, err := m.Chat(context.Background(), nil, nil, "", nil)
		if err != nil || resp.Content != "b" || a.calls != i {
			t.Fatalf("call %d: resp=%v err=%v a.calls=%d", i, resp, err, a.calls)
		}
	}
}
