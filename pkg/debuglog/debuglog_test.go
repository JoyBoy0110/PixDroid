package debuglog

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestRingKeepsNewest(t *testing.T) {
	l := New(10)
	for i := 0; i < 25; i++ {
		l.Addf("t", "line %d", i)
	}
	if l.Len() != 10 {
		t.Fatalf("len = %d", l.Len())
	}
	txt := l.Text()
	if strings.Contains(txt, "line 14") || !strings.Contains(txt, "line 24") || !strings.Contains(txt, "line 15") {
		t.Fatalf("wrong window:\n%s", txt)
	}
}

func TestRedactAndClip(t *testing.T) {
	l := New(10)
	l.Addf("t", "key gsk_abcdefghijklmnop1234 and Bearer abcdefghijklmnopqrstu ok")
	if strings.Contains(l.Text(), "gsk_abc") || strings.Contains(l.Text(), "abcdefghijklmnopqrstu") {
		t.Fatalf("secret leaked: %s", l.Text())
	}
	if got := Clip("a\nb"+strings.Repeat("x", 50), 10); !strings.HasSuffix(got, "…") || strings.Contains(got, "\n") {
		t.Fatalf("clip = %q", got)
	}
}

func TestFileMirrorAndClear(t *testing.T) {
	p := filepath.Join(t.TempDir(), "debug.log")
	l := New(10)
	l.SetFile(p)
	l.Addf("a", "hello")
	if b, _ := os.ReadFile(p); !strings.Contains(string(b), "hello") {
		t.Fatal("not mirrored")
	}
	l.Clear()
	if _, err := os.Stat(p); err == nil || l.Len() != 0 {
		t.Fatal("clear should remove entries and file")
	}
}

func TestDisableStopsRecordingAndClears(t *testing.T) {
	l := New(10)
	l.Addf("a", "one")
	l.SetEnabled(false)
	l.Addf("a", "two")
	if l.Len() != 0 || l.Enabled() {
		t.Fatalf("len=%d enabled=%v", l.Len(), l.Enabled())
	}
	l.SetEnabled(true)
	l.Addf("a", "three")
	if l.Len() != 1 || !strings.Contains(l.Text(), "three") {
		t.Fatal("recording should resume")
	}
}
