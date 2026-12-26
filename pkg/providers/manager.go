package providers

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"slices"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/debuglog"
)

// cooldown is how long a model that just failed is skipped before it is tried again.
const cooldown = 5 * time.Minute

type entry struct {
	name   string
	model  string
	p      LLMProvider // guarded text model
	vision LLMProvider // optional model used when the turn carries an image
}

// Manager is the LLMProvider the app uses. It holds the saved model profiles, lets the user
// switch the active one instantly (SetActive, no restart) and, when auto-swap is on, moves on
// to the next profile when a call fails with something a different model can fix
// (rate limit, outage, bad key, unknown model, timeout).
type Manager struct {
	vision  bool // this is the vision set: a failure names every model that was tried
	mu      sync.RWMutex
	entries []entry
	active  int
	auto    bool
	cool    map[string]time.Time
	skipped []string
}

// ModelStatus describes one profile for the UI.
type ModelStatus struct {
	Name           string `json:"name"`
	Model          string `json:"model"`
	Active         bool   `json:"active"`
	CoolingSeconds int    `json:"cooling_seconds"`
}

// NewManager builds the manager from cfg: the saved profiles, or the plain llm.* fields.
func NewManager(cfg *config.Config) (*Manager, error) {
	m := &Manager{cool: map[string]time.Time{}}
	if err := m.Reload(cfg); err != nil {
		return nil, err
	}
	return m, nil
}

// Reload rebuilds the profiles from cfg (after the user edits them).
func (m *Manager) Reload(cfg *config.Config) error {
	after := time.Duration(cfg.LLM.RetrySlowAfter) * time.Second
	profiles := cfg.Models.Profiles
	if len(profiles) == 0 {
		profiles = []config.ModelProfile{{
			Name: "Default", Model: cfg.LLM.Model, APIKey: cfg.LLM.APIKey,
			BaseURL: cfg.LLM.BaseURL, VisionModel: cfg.LLM.VisionModel,
		}}
	}
	var entries []entry
	var firstErr error
	var skipped []string
	active := -1
	// A list with everything switched off still has to answer, so the switches are ignored then.
	anyOn := slices.ContainsFunc(profiles, func(p config.ModelProfile) bool { return !p.Disabled })
	for _, pr := range profiles {
		if pr.Disabled && anyOn {
			continue
		}
		p, err := NewAnyLLMAdapter(pr.Model, pr.APIKey, pr.BaseURL)
		if err != nil {
			if len(cfg.Models.Profiles) == 0 {
				return err // single-model setup: surface the error as before
			}
			if firstErr == nil {
				firstErr = fmt.Errorf("profile %q: %w", pr.Name, err)
			}
			skipped = append(skipped, fmt.Sprintf("%s: %v", pr.Name, err))
			debuglog.Default.Addf("model", "saved model %q is not usable and was skipped: %v", pr.Name, err)
			continue // a broken saved profile must not take the others down
		}
		e := entry{name: pr.Name, model: pr.Model, p: Guard(p, after)}
		if v := strings.TrimSpace(pr.VisionModel); v != "" && v != pr.Model {
			if vp, err := NewAnyLLMAdapter(v, pr.APIKey, pr.BaseURL); err == nil {
				e.vision = Guard(vp, after)
			}
		}
		if pr.Name == cfg.Models.Active {
			active = len(entries)
		}
		entries = append(entries, e)
	}
	if len(entries) == 0 {
		if firstErr == nil {
			firstErr = errors.New("no model configured")
		}
		return firstErr
	}
	if active < 0 {
		active = 0
	}
	m.mu.Lock()
	m.entries, m.active, m.auto = entries, active, cfg.Models.AutoSwap && len(entries) > 1
	m.skipped = skipped
	m.cool = map[string]time.Time{}
	m.mu.Unlock()
	return nil
}

// Skipped lists saved profiles that could not be built at the last Reload, with the reason.
func (m *Manager) Skipped() []string {
	m.mu.RLock()
	defer m.mu.RUnlock()
	return append([]string(nil), m.skipped...)
}

// SetActive switches to the named profile immediately.
func (m *Manager) SetActive(name string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	for i, e := range m.entries {
		if e.name == name {
			m.active = i
			delete(m.cool, name)
			debuglog.Default.Addf("model", "switched to %s (%s)", e.name, e.model)
			return nil
		}
	}
	return fmt.Errorf("no saved model named %q", name)
}

// Status lists the profiles with the active one and any cooling down.
func (m *Manager) Status() []ModelStatus {
	m.mu.RLock()
	defer m.mu.RUnlock()
	out := make([]ModelStatus, 0, len(m.entries))
	for i, e := range m.entries {
		s := ModelStatus{Name: e.name, Model: e.model, Active: i == m.active}
		if until, ok := m.cool[e.name]; ok {
			if left := time.Until(until); left > 0 {
				s.CoolingSeconds = int(left.Seconds()) + 1
			}
		}
		out = append(out, s)
	}
	return out
}

// Next makes the following saved profile the active one (wrapping around) and returns it.
func (m *Manager) Next() (ModelStatus, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if len(m.entries) < 2 {
		return ModelStatus{}, errors.New("only one model is saved")
	}
	m.active = (m.active + 1) % len(m.entries)
	e := m.entries[m.active]
	delete(m.cool, e.name)
	debuglog.Default.Addf("model", "switched to %s (%s)", e.name, e.model)
	return ModelStatus{Name: e.name, Model: e.model, Active: true}, nil
}

var errNoVision = errors.New("no vision model is saved")

func (m *Manager) GetDefaultModel() string {
	m.mu.RLock()
	defer m.mu.RUnlock()
	return m.entries[m.active].model
}

// order returns the profiles to try, best first: the active one, then the rest in saved order;
// profiles that failed recently go last, soonest to be free first. With auto-swap off only the active one is returned.
func (m *Manager) order(ctx context.Context) []entry {
	m.mu.RLock()
	defer m.mu.RUnlock()
	start := m.active
	preferred := -1
	if want := preferredFrom(ctx); want != "" {
		for i, e := range m.entries {
			if strings.EqualFold(e.name, want) || strings.EqualFold(e.model, want) {
				preferred = i
				break
			}
		}
	}
	if preferred >= 0 {
		start = preferred
	}
	first := m.entries[start]
	if !m.auto {
		// Auto-swap off: still fall back to the active model if the mode's model fails.
		if start != m.active {
			return []entry{first, m.entries[m.active]}
		}
		return []entry{first}
	}
	now := time.Now()
	var ready, cooling []entry
	for i := 0; i < len(m.entries); i++ {
		e := m.entries[(start+i)%len(m.entries)]
		if until, ok := m.cool[e.name]; ok && now.Before(until) {
			cooling = append(cooling, e)
		} else {
			ready = append(ready, e)
		}
	}
	sort.SliceStable(cooling, func(i, j int) bool { return m.cool[cooling[i].name].Before(m.cool[cooling[j].name]) })
	return append(ready, cooling...)
}

// markFailed puts a model on hold: for the time the server asked for when that is shorter, else cooldown.
func (m *Manager) markFailed(name string, err error) {
	d := cooldown
	if hint, ok := retryHint(err); ok && hint < d {
		d = hint
	}
	m.mu.Lock()
	m.cool[name] = time.Now().Add(d)
	m.mu.Unlock()
}

func (m *Manager) clearCooldown(name string) {
	m.mu.Lock()
	delete(m.cool, name)
	m.mu.Unlock()
}

func hasImage(messages []Message) bool {
	for i := len(messages) - 1; i >= 0 && i >= len(messages)-3; i-- {
		if len(messages[i].Media) > 0 {
			return true
		}
	}
	return false
}

func (e entry) pick(messages []Message) LLMProvider {
	if e.vision != nil && hasImage(messages) {
		return e.vision
	}
	return e.p
}

func (m *Manager) Chat(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}) (*LLMResponse, error) {
	return m.run(ctx, func(e entry) (*LLMResponse, bool, error) {
		resp, err := e.pick(messages).Chat(ctx, messages, tools, model, options)
		return resp, false, err
	})
}

// run tries the models in order. attempt returns the reply, whether text already reached the user, and the
// error. When every model is busy it waits once (cancellable) and goes through the list again.
func (m *Manager) run(ctx context.Context, attempt func(entry) (*LLMResponse, bool, error)) (*LLMResponse, error) {
	for pass := 0; ; pass++ {
		var fails []string
		var lastErr, busy error
		hint := time.Duration(-1)
		list := m.order(ctx)
		for i, e := range list {
			resp, shown, err := attempt(e)
			if err == nil && !shown && isEmptyReply(resp) && i < len(list)-1 && ctx.Err() == nil {
				err = fmt.Errorf("%w (finish reason %q)", errEmptyReply, resp.FinishReason)
			}
			if err == nil {
				m.clearCooldown(e.name)
				debuglog.Default.Addf("model", "answered by %s", e.name)
				return resp, nil
			}
			lastErr = err
			fails = append(fails, e.name+" – "+Reason(err))
			// Never swap once text has reached the user: the reply would be duplicated.
			if ctx.Err() != nil || shown {
				return nil, m.explain(err, fails)
			}
			if !swappable(err) {
				m.logNoSwap(err, len(list))
				return nil, m.explain(err, fails)
			}
			wait, hinted := retryHint(err)
			if !tooLarge(err) { // the next, smaller request fits: no reason to skip this model for it
				m.markFailed(e.name, err)
			}
			if Transient(err) {
				busy = err
				if hinted && (hint < 0 || wait < hint) {
					hint = wait
				}
			}
			if i < len(list)-1 {
				debuglog.Default.Addf("model", "%s failed (%s); trying %s", e.name, short(err), list[i+1].name)
			}
		}
		m.logNoSwap(lastErr, len(list))
		if busy == nil {
			return nil, m.explain(lastErr, fails)
		}
		if hint < 0 {
			hint = time.Second
		}
		if pass > 0 || hint > maxRetryWait {
			return nil, m.explain(busy, fails)
		}
		debuglog.Default.Addf("model", "every model is busy; waiting %s before asking again", hint)
		select {
		case <-ctx.Done():
			return nil, ctx.Err()
		case <-time.After(hint):
		}
	}
}

// explain wraps the final error of the vision set so the user is told which vision models failed and why.
func (m *Manager) explain(err error, fails []string) error {
	if !m.vision || len(fails) == 0 || errors.Is(err, context.Canceled) {
		return err
	}
	return &VisionError{Reasons: fails, Err: err}
}

// VisionError is returned when every vision model failed for a picture.
type VisionError struct {
	Reasons []string
	Err     error
}

func (e *VisionError) Error() string {
	return "vision models failed: " + strings.Join(e.Reasons, "; ") + " [" + short(e.Err) + "]"
}

func (e *VisionError) Unwrap() error { return e.Err }

// Reason is a short plain-words cause for a model failure.
func Reason(err error) string {
	s := strings.ToLower(err.Error())
	has := func(w ...string) bool {
		for _, k := range w {
			if strings.Contains(s, k) {
				return true
			}
		}
		return false
	}
	switch {
	case has("404", "not found", "not_found", "does not exist", "decommissioned", "deprecated"):
		return "model not found (404), check the model name"
	case has("401", "403", "unauthorized", "forbidden", "api key", "api_key", "authentication", "permission"):
		return "key rejected"
	case has("429", "rate limit", "rate_limit", "quota", "exceeded"):
		return "rate limited"
	case has("timeout", "timed out", "deadline", "502", "503", "504", "overloaded", "unavailable", "connection", "no such host", "eof"):
		return "not responding"
	case has("400", "image", "vision", "multimodal", "unsupported"):
		return "this model cannot read pictures"
	}
	return short(err)
}

// logNoSwap says why a failed call was not retried on another model, so the debug log explains it.
func (m *Manager) logNoSwap(err error, tried int) {
	m.mu.RLock()
	saved, auto := len(m.entries), m.auto
	m.mu.RUnlock()
	if !swappable(err) {
		debuglog.Default.Addf("model", "not swapping: this error comes from the request itself")
		return
	}
	switch {
	case saved < 2:
		debuglog.Default.Addf("model", "not swapping: only %d model is saved (add another in Models)", saved)
	case !auto:
		debuglog.Default.Addf("model", "not swapping: Auto-swap is OFF in Models")
	default:
		debuglog.Default.Addf("model", "no model left to try (%d of %d tried)", tried, saved)
	}
}

func (m *Manager) ChatStream(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	return m.run(ctx, func(e entry) (*LLMResponse, bool, error) {
		var gotOutput atomic.Bool
		p := e.pick(messages)
		if sp, ok := p.(StreamingProvider); ok {
			resp, err := sp.ChatStream(ctx, messages, tools, model, options, func(d string) {
				gotOutput.Store(true)
				onDelta(d)
			})
			return resp, gotOutput.Load(), err
		}
		resp, err := p.Chat(ctx, messages, tools, model, options)
		if err == nil && resp != nil && resp.Content != "" {
			onDelta(resp.Content)
		}
		return resp, false, err
	})
}

// errEmptyReply marks a call that succeeded but produced neither text nor a tool call. Some models do this
// (for example after a tool result); the user would see "no response", so the next model gets the turn.
var errEmptyReply = errors.New("empty reply: the model returned no text and no tool call")

func isEmptyReply(r *LLMResponse) bool {
	return r != nil && strings.TrimSpace(r.Content) == "" && len(r.ToolCalls) == 0
}

// tooLarge reports a request too large for this model right now (HTTP 413).
func tooLarge(err error) bool {
	status, _ := apiResponse(err)
	return status == http.StatusRequestEntityTooLarge || strings.Contains(strings.ToLower(err.Error()), "request too large")
}

// swappable reports whether trying a different model could fix err. Errors caused by the
// request itself (for example a prompt that is too long) are returned as they are.
func swappable(err error) bool {
	if err == nil || errors.Is(err, context.Canceled) {
		return false
	}
	if errors.Is(err, context.DeadlineExceeded) {
		return true
	}
	if errors.Is(err, errEmptyReply) || tooLarge(err) {
		return true
	}
	s := strings.ToLower(err.Error())
	for _, k := range []string{
		"429", "rate limit", "rate_limit", "quota", "exceeded", "overloaded", "capacity",
		"500", "502", "503", "504", "unavailable", "internal server", "bad gateway",
		"401", "403", "unauthorized", "forbidden", "invalid api key", "invalid_api_key", "authentication", "permission",
		"404", "not found", "not_found", "model_not_found", "does not exist",
		"timeout", "timed out", "deadline", "connection", "eof", "reset by peer", "no such host", "network",
		"decommissioned", "deprecated", "tokens per", "thought_signature",
	} {
		if strings.Contains(s, k) {
			return true
		}
	}
	return false
}

func short(err error) string {
	s := strings.Join(strings.Fields(err.Error()), " ")
	if len(s) > 120 {
		s = s[:120] + "…"
	}
	return s
}
