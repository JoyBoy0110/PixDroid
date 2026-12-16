package dailyreview

import (
	"testing"
	"time"
)

func at(h, m int) time.Time { return time.Date(2026, 12, 16, h, m, 0, 0, time.Local) }

func TestDueAndOncePerDay(t *testing.T) {
	s := New(t.TempDir(), true, "08:00", "")
	var runs int
	var sent string
	s.Handle = func(prompt string) (string, error) { runs++; return "Good morning", nil }
	s.Send = func(text string) { sent = text }

	s.Now = func() time.Time { return at(7, 59) }
	s.Tick()
	if runs != 0 {
		t.Fatal("must not run before the scheduled time")
	}
	s.Now = func() time.Time { return at(8, 0) }
	s.Tick()
	s.Tick()
	if runs != 1 || sent != "Good morning" {
		t.Fatalf("expected exactly one run, got %d (sent %q)", runs, sent)
	}
	// Next day runs again.
	s.Now = func() time.Time { return at(8, 5).AddDate(0, 0, 1) }
	s.Tick()
	if runs != 2 {
		t.Fatalf("expected a second run the next day, got %d", runs)
	}
}

func TestDisabledAndBadTime(t *testing.T) {
	s := New(t.TempDir(), false, "08:00", "")
	if s.Due(at(9, 0)) {
		t.Fatal("disabled service must never be due")
	}
	s = New(t.TempDir(), true, "nonsense", "")
	if s.Due(at(9, 0)) {
		t.Fatal("invalid time must never be due")
	}
}

func TestUsesDefaultPromptWhenEmpty(t *testing.T) {
	s := New(t.TempDir(), true, "00:00", "")
	var got string
	s.Handle = func(p string) (string, error) { got = p; return "", nil }
	s.Now = func() time.Time { return at(1, 0) }
	s.Tick()
	if got != DefaultPrompt {
		t.Fatal("empty prompt should fall back to DefaultPrompt")
	}
}
