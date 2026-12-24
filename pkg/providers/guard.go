package providers

import (
	"context"
	"errors"
	"sync/atomic"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/debuglog"
)

// Hosted models sometimes stall on one request (0.5s for the same call that takes 20s+ next
// time). Because the stall is random, abandoning a slow attempt and asking again is usually
// far faster than waiting. Guard wraps a provider so EVERY model call (chat, summaries,
// translate, event extraction, sub-agents) gets that protection:
//
//   - Chat: the first attempt is cut after 3×`after` (nothing shows whether it is still writing); the retry has no extra limit.
//   - ChatStream: the first attempt is cut only if no text or tool data has arrived within
//     `after`; once the model is producing output it is never interrupted.
//
// Only one retry is made, so the worst case is `after` of extra waiting.
type guarded struct {
	inner LLMProvider
	after time.Duration
}

type guardedStream struct {
	guarded
	stream StreamingProvider
}

// Guard returns p unchanged when after <= 0.
func Guard(p LLMProvider, after time.Duration) LLMProvider {
	if p == nil || after <= 0 {
		return p
	}
	g := guarded{inner: p, after: after}
	if sp, ok := p.(StreamingProvider); ok {
		return &guardedStream{guarded: g, stream: sp}
	}
	return &g
}

func (g *guarded) GetDefaultModel() string { return g.inner.GetDefaultModel() }

func (g *guarded) Chat(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}) (*LLMResponse, error) {
	start := time.Now()
	actx, cancel := context.WithTimeout(ctx, 3*g.after)
	resp, err := g.inner.Chat(actx, messages, tools, model, options)
	cancel()
	if err == nil || !slowAttempt(ctx, actx, err) {
		return resp, err
	}
	debuglog.Default.Addf("slow", "model call stalled for %s; asking again", time.Since(start).Round(time.Millisecond))
	return g.inner.Chat(ctx, messages, tools, model, options)
}

func (g *guardedStream) ChatStream(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	start := time.Now()
	actx, cancel := context.WithCancel(ctx)
	var gotOutput atomic.Bool
	var stalled atomic.Bool
	timer := time.AfterFunc(g.after, func() {
		if !gotOutput.Load() {
			stalled.Store(true)
			cancel()
		}
	})
	resp, err := g.stream.ChatStream(actx, messages, tools, model, options, func(d string) {
		if gotOutput.CompareAndSwap(false, true) {
			timer.Stop()
		}
		if d != "" { // "" only says the model is alive (thinking or writing a tool call)
			onDelta(d)
		}
	})
	timer.Stop()
	cancel()
	if err == nil || ctx.Err() != nil || !stalled.Load() || gotOutput.Load() {
		return resp, err
	}
	debuglog.Default.Addf("slow", "model produced nothing for %s; asking again", time.Since(start).Round(time.Millisecond))
	return g.stream.ChatStream(ctx, messages, tools, model, options, func(d string) {
		if d != "" {
			onDelta(d)
		}
	})
}

// slowAttempt reports whether err came from our own per-attempt deadline (not the caller's
// context and not a real provider error).
func slowAttempt(parent, attempt context.Context, err error) bool {
	if parent.Err() != nil {
		return false
	}
	return errors.Is(attempt.Err(), context.DeadlineExceeded)
}
