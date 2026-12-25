package providers

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"regexp"
	"sync/atomic"
	"testing"
	"time"
)

var regexpStream = regexp.MustCompile(`"stream":\s*true`)

// limitedServer answers 429 with retryAfter for the first `limited` requests, then succeeds.
func limitedServer(t *testing.T, limited int32, retryAfter string, hits *atomic.Int32) LLMProvider {
	t.Helper()
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		if hits.Add(1) <= limited {
			w.Header().Set("Retry-After", retryAfter)
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusTooManyRequests)
			_, _ = io.WriteString(w, `{"error":{"message":"Rate limit reached on tokens per minute","code":"rate_limit_exceeded"}}`)
			return
		}
		if regexpStream.Match(body) {
			w.Header().Set("Content-Type", "text/event-stream")
			_, _ = io.WriteString(w, `data: {"id":"1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"ok"},"finish_reason":"stop"}]}`+"\n\ndata: [DONE]\n\n")
			return
		}
		w.Header().Set("Content-Type", "application/json")
		_, _ = io.WriteString(w, `{"id":"1","object":"chat.completion","choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}`)
	}))
	t.Cleanup(srv.Close)
	p, err := NewAnyLLMAdapter("test-model", "k", srv.URL)
	if err != nil {
		t.Fatal(err)
	}
	return p
}

func managerOf(ps ...LLMProvider) *Manager {
	m := &Manager{cool: map[string]time.Time{}, auto: len(ps) > 1}
	for i, p := range ps {
		name := string(rune('a' + i))
		m.entries = append(m.entries, entry{name: name, model: name, p: p})
	}
	return m
}

func call(ctx context.Context, m *Manager, stream bool) (*LLMResponse, error) {
	msgs := []Message{{Role: "user", Content: "hi"}}
	if stream {
		return m.ChatStream(ctx, msgs, nil, "", nil, func(string) {})
	}
	return m.Chat(ctx, msgs, nil, "", nil)
}

func TestRateLimitedModelSwapsWithoutWaiting(t *testing.T) {
	for _, stream := range []bool{false, true} {
		var a, b atomic.Int32
		m := managerOf(limitedServer(t, 99, "15", &a), limitedServer(t, 0, "", &b))
		start := time.Now()
		resp, err := call(context.Background(), m, stream)
		if err != nil || resp.Content != "ok" || a.Load() != 1 || time.Since(start) > 2*time.Second {
			t.Fatalf("stream=%v resp=%v err=%v hits=%d took=%s", stream, resp, err, a.Load(), time.Since(start))
		}
	}
}

func TestBusyModelIsRetriedOnceAfterTheHint(t *testing.T) {
	for _, stream := range []bool{false, true} {
		var a atomic.Int32
		m := managerOf(limitedServer(t, 1, "0.2", &a))
		start := time.Now()
		resp, err := call(context.Background(), m, stream)
		if err != nil || resp.Content != "ok" || a.Load() != 2 || time.Since(start) < 200*time.Millisecond {
			t.Fatalf("stream=%v resp=%v err=%v hits=%d took=%s", stream, resp, err, a.Load(), time.Since(start))
		}
		if m.Status()[0].CoolingSeconds != 0 {
			t.Fatal("success must clear the cooldown")
		}
	}
}

func TestRetryWaitIsCancellable(t *testing.T) {
	var a atomic.Int32
	m := managerOf(limitedServer(t, 99, "20", &a))
	ctx, cancel := context.WithCancel(context.Background())
	time.AfterFunc(200*time.Millisecond, cancel)
	start := time.Now()
	if _, err := call(ctx, m, true); !errors.Is(err, context.Canceled) || time.Since(start) > 2*time.Second {
		t.Fatalf("err=%v took=%s", err, time.Since(start))
	}
}

func TestLongHintReturnsAtOnce(t *testing.T) {
	var a atomic.Int32
	m := managerOf(limitedServer(t, 99, "120", &a))
	start := time.Now()
	_, err := call(context.Background(), m, false)
	if !Transient(err) || a.Load() != 1 || time.Since(start) > 2*time.Second {
		t.Fatalf("err=%v hits=%d took=%s", err, a.Load(), time.Since(start))
	}
}

func TestRetryHintFromMessage(t *testing.T) {
	for msg, want := range map[string]time.Duration{
		"Please try again in 7.66s. Visit": 7660 * time.Millisecond,
		"try again in 1m2.5s":              62500 * time.Millisecond,
		"try again in 320ms.":              320 * time.Millisecond,
	} {
		if got, ok := retryHint(errors.New(msg)); !ok || got != want {
			t.Errorf("%q: got %v %v", msg, got, ok)
		}
	}
	if Transient(errors.New("413 request too large on tokens per minute, rate_limit_exceeded")) {
		t.Error("a too-large request must not be retried")
	}
}
