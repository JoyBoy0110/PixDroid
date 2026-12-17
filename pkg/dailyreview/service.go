// Package dailyreview runs a once-a-day briefing at a configured local time.
package dailyreview

import (
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/logger"
)

// DefaultPrompt is used when the config does not set one. It relies on the calendar and
// notification tools, so those categories must be enabled for a full briefing.
const DefaultPrompt = `Daily review. Do these with your tools, then write one short briefing (under 150 words):
1. Today's calendar: list today's events in time order and point out conflicts or long gaps.
2. Notifications: read notifications from roughly the last 12 hours and mention only what matters, grouped by app. Skip ads and chatter.
3. Reminders: check long-term memory for anything due or relevant today.
If a source is unavailable, say so in one line and continue. Use the user's preferred language. Start with "Good morning".`

// Handler runs the review and returns the text to deliver.
type Handler func(prompt string) (string, error)

// Deliver sends the finished briefing to the user.
type Deliver func(text string)

// Service checks the clock and fires the review at most once per day.
type Service struct {
	dataDir string
	mu      sync.Mutex
	stop    chan struct{}

	Enabled bool
	At      string // "HH:MM" local time
	Prompt  string
	Handle  Handler
	Send    Deliver
	Now     func() time.Time // injectable for tests
}

func New(dataDir string, enabled bool, at, prompt string) *Service {
	return &Service{dataDir: dataDir, Enabled: enabled, At: at, Prompt: prompt, Now: time.Now}
}

func (s *Service) lastRunFile() string { return filepath.Join(s.dataDir, "dailyreview.last") }

func (s *Service) lastRun() string {
	b, _ := os.ReadFile(s.lastRunFile())
	return strings.TrimSpace(string(b))
}

// Due reports whether the review should run now: enabled, the configured minute has
// been reached today, and it has not already run today.
func (s *Service) Due(now time.Time) bool {
	if !s.Enabled {
		return false
	}
	t, err := time.Parse("15:04", s.At)
	if err != nil {
		return false
	}
	if now.Hour()*60+now.Minute() < t.Hour()*60+t.Minute() {
		return false
	}
	return s.lastRun() != now.Format("2006-01-02")
}

// Tick runs the review if it is due. It is exported so tests can drive the clock.
func (s *Service) Tick() {
	now := s.Now()
	if !s.Due(now) || s.Handle == nil {
		return
	}
	// Mark first so a slow or failing run is never repeated in a loop.
	_ = os.MkdirAll(s.dataDir, 0o755)
	_ = os.WriteFile(s.lastRunFile(), []byte(now.Format("2006-01-02")), 0o644)

	prompt := s.Prompt
	if strings.TrimSpace(prompt) == "" {
		prompt = DefaultPrompt
	}
	text, err := s.Handle(prompt)
	if err != nil {
		logger.ErrorCF("dailyreview", "Daily review failed", map[string]interface{}{"error": err.Error()})
		return
	}
	if strings.TrimSpace(text) != "" && s.Send != nil {
		s.Send(text)
	}
}

func (s *Service) Start() {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.stop != nil || !s.Enabled {
		return
	}
	s.stop = make(chan struct{})
	go func(stop chan struct{}) {
		t := time.NewTicker(30 * time.Second)
		defer t.Stop()
		s.Tick() // catch up if the app was started after the scheduled time
		for {
			select {
			case <-t.C:
				s.Tick()
			case <-stop:
				return
			}
		}
	}(s.stop)
}

func (s *Service) Stop() {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.stop != nil {
		close(s.stop)
		s.stop = nil
	}
}

// Gate lets one review run at a time: a scheduled run, "Send now" in the app and the widget's refresh button
// could otherwise all fire together and post the report several times.
type Gate struct {
	mu   sync.Mutex
	last time.Time
}

// Window is how long after a review started another one is refused.
const Window = 90 * time.Second

// Try returns true for the first caller; later callers inside the window get false.
func (g *Gate) Try(now time.Time) bool {
	g.mu.Lock()
	defer g.mu.Unlock()
	if !g.last.IsZero() && now.Sub(g.last) < Window {
		return false
	}
	g.last = now
	return true
}

// ReviewGate is shared by every way of starting a review.
var ReviewGate Gate
