// Package routines holds the user's saved multi-step routines ("good night", "leaving home").
// A routine is plain instructions the agent carries out with its tools, triggered by a phrase
// the user says or types, by the app's Run button, or by a daily time.
package routines

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
	"unicode"
)

type Routine struct {
	Name         string   `json:"name"`
	Phrases      []string `json:"phrases"`      // extra phrases that trigger it (the name always does)
	Instructions string   `json:"instructions"` // what to do, in plain words
	Time         string   `json:"time"`         // optional "HH:MM" daily schedule
}

const (
	maxRoutines     = 30
	maxInstructions = 2000
)

// Store keeps routines in one JSON file and remembers which scheduled ones ran today.
type Store struct {
	mu   sync.Mutex
	dir  string
	last map[string]string // routine name -> date it last ran
	Now  func() time.Time
}

func NewStore(dir string) *Store {
	return &Store{dir: dir, last: map[string]string{}, Now: time.Now}
}

func (s *Store) file() string { return filepath.Join(s.dir, "routines.json") }

// Normalize lowercases and keeps letters and digits, so "Good night!" matches "good night".
func Normalize(text string) string {
	var b strings.Builder
	space := false
	for _, r := range strings.ToLower(text) {
		switch {
		case unicode.IsLetter(r) || unicode.IsDigit(r):
			b.WriteRune(r)
			space = false
		case !space && b.Len() > 0:
			b.WriteRune(' ')
			space = true
		}
	}
	return strings.TrimSpace(b.String())
}

// Validate cleans and checks a list before it is saved.
func Validate(list []Routine) ([]Routine, error) {
	if len(list) > maxRoutines {
		return nil, errors.New("too many routines")
	}
	seen := map[string]bool{}
	out := make([]Routine, 0, len(list))
	for _, r := range list {
		r.Name = strings.TrimSpace(r.Name)
		r.Instructions = strings.TrimSpace(r.Instructions)
		if r.Name == "" || r.Instructions == "" {
			return nil, errors.New("every routine needs a name and instructions")
		}
		if len([]rune(r.Instructions)) > maxInstructions {
			return nil, errors.New("instructions too long")
		}
		key := Normalize(r.Name)
		if seen[key] {
			return nil, errors.New("duplicate routine name: " + r.Name)
		}
		seen[key] = true
		if r.Time != "" {
			if _, err := time.Parse("15:04", r.Time); err != nil {
				return nil, errors.New("time must be HH:MM")
			}
		}
		var ph []string
		for _, p := range r.Phrases {
			if p = strings.TrimSpace(p); p != "" {
				ph = append(ph, p)
			}
		}
		r.Phrases = ph
		out = append(out, r)
	}
	return out, nil
}

func (s *Store) List() []Routine {
	s.mu.Lock()
	defer s.mu.Unlock()
	b, err := os.ReadFile(s.file())
	if err != nil {
		return []Routine{}
	}
	var list []Routine
	if json.Unmarshal(b, &list) != nil {
		return []Routine{}
	}
	return list
}

func (s *Store) Save(list []Routine) error {
	list, err := Validate(list)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := os.MkdirAll(s.dir, 0o755); err != nil {
		return err
	}
	b, _ := json.MarshalIndent(list, "", "  ")
	tmp := s.file() + ".tmp"
	if err := os.WriteFile(tmp, b, 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, s.file())
}

// Match finds the routine whose name or phrase equals the whole message.
func (s *Store) Match(text string) (Routine, bool) {
	t := Normalize(text)
	if t == "" {
		return Routine{}, false
	}
	for _, r := range s.List() {
		if Normalize(r.Name) == t {
			return r, true
		}
		for _, p := range r.Phrases {
			if Normalize(p) == t {
				return r, true
			}
		}
	}
	return Routine{}, false
}

// Prompt is what the agent receives when a routine runs.
func Prompt(r Routine) string {
	return "Run my routine \"" + r.Name + "\" now. Carry out every step below with your tools, in order, skipping a step only if its tool is unavailable (say which). " +
		"Then confirm in one or two short lines what you did.\n\n" + r.Instructions
}

// Resolve turns a message that is exactly a routine trigger into the routine prompt.
func (s *Store) Resolve(text string) (string, bool) {
	r, ok := s.Match(text)
	if !ok {
		return "", false
	}
	return Prompt(r), true
}

// DueNow returns the scheduled routines that should run at now and marks them as run today.
func (s *Store) DueNow() []Routine {
	now := s.Now()
	today := now.Format("2006-01-02")
	list := s.List()
	s.mu.Lock()
	defer s.mu.Unlock()
	var due []Routine
	for _, r := range list {
		if r.Time == "" {
			continue
		}
		t, err := time.Parse("15:04", r.Time)
		if err != nil || now.Hour()*60+now.Minute() < t.Hour()*60+t.Minute() {
			continue
		}
		if s.last[r.Name] == today {
			continue
		}
		s.last[r.Name] = today
		due = append(due, r)
	}
	return due
}
