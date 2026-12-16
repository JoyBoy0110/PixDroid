// Package debuglog keeps a small in-memory trail of what the agent did (what the model was
// offered, what it called, what came back) so a problem can be diagnosed from the phone.
package debuglog

import (
	"fmt"
	"os"
	"regexp"
	"strings"
	"sync"
	"time"
)

// Entry is one line of the trail.
type Entry struct {
	Time time.Time
	Kind string
	Msg  string
}

// Log is a bounded, thread-safe ring of entries, optionally mirrored to a file.
type Log struct {
	mu      sync.Mutex
	entries []Entry
	max     int
	file    string
	off     bool
}

// Default is the process-wide log used by the agent.
var Default = New(400)

func New(max int) *Log {
	if max < 10 {
		max = 10
	}
	return &Log{max: max}
}

var secretRe = regexp.MustCompile(`(?i)(gsk_[A-Za-z0-9]{10,}|sk-[A-Za-z0-9_\-]{16,}|AIza[0-9A-Za-z_\-]{20,}|bearer\s+[A-Za-z0-9._\-]{16,})`)

// Redact hides anything that looks like an API key or bearer token.
func Redact(s string) string { return secretRe.ReplaceAllString(s, "[redacted]") }

// Clip shortens s to n runes, marking the cut.
func Clip(s string, n int) string {
	s = strings.ReplaceAll(strings.ReplaceAll(s, "\r", " "), "\n", " ⏎ ")
	r := []rune(s)
	if len(r) <= n {
		return s
	}
	return string(r[:n]) + "…"
}

// SetEnabled turns recording on or off. Turning it off also forgets what was recorded.
func (l *Log) SetEnabled(on bool) {
	l.mu.Lock()
	l.off = !on
	l.mu.Unlock()
	if !on {
		l.Clear()
	}
}

// Enabled reports whether entries are being recorded.
func (l *Log) Enabled() bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	return !l.off
}

// SetFile mirrors new entries to path (best effort; the file is cut when it grows past 256 KB).
func (l *Log) SetFile(path string) {
	l.mu.Lock()
	l.file = path
	l.mu.Unlock()
}

// Addf records a line. It never panics and never blocks on I/O errors.
func (l *Log) Addf(kind, format string, args ...interface{}) {
	l.mu.Lock()
	off := l.off
	l.mu.Unlock()
	if off {
		return
	}
	e := Entry{Time: time.Now(), Kind: kind, Msg: Redact(fmt.Sprintf(format, args...))}
	l.mu.Lock()
	l.entries = append(l.entries, e)
	if len(l.entries) > l.max {
		l.entries = append([]Entry(nil), l.entries[len(l.entries)-l.max:]...)
	}
	file := l.file
	l.mu.Unlock()
	if file != "" {
		appendFile(file, format1(e))
	}
}

func format1(e Entry) string {
	return fmt.Sprintf("%s %-7s %s\n", e.Time.Format("15:04:05.000"), e.Kind, e.Msg)
}

func appendFile(path, line string) {
	if st, err := os.Stat(path); err == nil && st.Size() > 256*1024 {
		if b, err := os.ReadFile(path); err == nil && len(b) > 128*1024 {
			_ = os.WriteFile(path, b[len(b)/2:], 0o644)
		}
	}
	f, err := os.OpenFile(path, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0o644)
	if err != nil {
		return
	}
	defer func() { _ = f.Close() }()
	_, _ = f.WriteString(line)
}

// Text renders the trail, oldest first.
func (l *Log) Text() string {
	l.mu.Lock()
	defer l.mu.Unlock()
	var b strings.Builder
	for _, e := range l.entries {
		b.WriteString(format1(e))
	}
	return b.String()
}

// Len reports how many entries are held.
func (l *Log) Len() int {
	l.mu.Lock()
	defer l.mu.Unlock()
	return len(l.entries)
}

// Clear empties the trail (and the mirror file).
func (l *Log) Clear() {
	l.mu.Lock()
	l.entries = nil
	file := l.file
	l.mu.Unlock()
	if file != "" {
		_ = os.Remove(file)
	}
}
