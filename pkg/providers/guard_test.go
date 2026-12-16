package providers

import (
	"context"
	"errors"
	"sync/atomic"
	"testing"
	"time"
)

type slowThenFast struct {
	calls atomic.Int32
	delay time.Duration
}

func (s *slowThenFast) GetDefaultModel() string { return "m" }
func (s *slowThenFast) Chat(ctx context.Context, _ []Message, _ []ToolDefinition, _ string, _ map[string]interface{}) (*LLMResponse, error) {
	if s.calls.Add(1) == 1 {
		select {
		case <-time.After(s.delay):
		case <-ctx.Done():
			return nil, ctx.Err()
		}
	}
	return &LLMResponse{Content: "ok"}, nil
}
func (s *slowThenFast) ChatStream(ctx context.Context, m []Message, t []ToolDefinition, model string, o map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	r, err := s.Chat(ctx, m, t, model, o)
	if err == nil {
		onDelta("ok")
	}
	return r, err
}

func TestGuardRetriesAStalledCall(t *testing.T) {
	inner := &slowThenFast{delay: 5 * time.Second}
	p := Guard(inner, 50*time.Millisecond)
	start := time.Now()
	resp, err := p.Chat(context.Background(), nil, nil, "m", nil)
	if err != nil || resp.Content != "ok" || inner.calls.Load() != 2 {
		t.Fatalf("resp=%v err=%v calls=%d", resp, err, inner.calls.Load())
	}
	if time.Since(start) > time.Second {
		t.Fatal("should not wait for the stalled attempt")
	}
}

func TestGuardStreamRetriesBeforeFirstOutput(t *testing.T) {
	inner := &slowThenFast{delay: 5 * time.Second}
	p := Guard(inner, 50*time.Millisecond).(StreamingProvider)
	got := ""
	resp, err := p.ChatStream(context.Background(), nil, nil, "m", nil, func(d string) { got += d })
	if err != nil || resp.Content != "ok" || got != "ok" || inner.calls.Load() != 2 {
		t.Fatalf("resp=%v err=%v got=%q calls=%d", resp, err, got, inner.calls.Load())
	}
}

type failing struct{ calls atomic.Int32 }

func (f *failing) GetDefaultModel() string { return "m" }
func (f *failing) Chat(context.Context, []Message, []ToolDefinition, string, map[string]interface{}) (*LLMResponse, error) {
	f.calls.Add(1)
	return nil, errors.New("401 unauthorized")
}

func TestGuardDoesNotRetryRealErrorsOrCancel(t *testing.T) {
	f := &failing{}
	if _, err := Guard(f, time.Second).Chat(context.Background(), nil, nil, "m", nil); err == nil || f.calls.Load() != 1 {
		t.Fatalf("real errors must pass through once, calls=%d", f.calls.Load())
	}
	inner := &slowThenFast{delay: 5 * time.Second}
	ctx, cancel := context.WithCancel(context.Background())
	go func() { time.Sleep(20 * time.Millisecond); cancel() }()
	if _, err := Guard(inner, time.Second).Chat(ctx, nil, nil, "m", nil); err == nil || inner.calls.Load() != 1 {
		t.Fatalf("user cancel must not retry, calls=%d err=%v", inner.calls.Load(), err)
	}
}

func TestGuardOffReturnsProviderUnchanged(t *testing.T) {
	f := &failing{}
	if Guard(f, 0) != LLMProvider(f) {
		t.Fatal("after<=0 should not wrap")
	}
}
