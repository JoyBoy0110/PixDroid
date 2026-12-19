package gateway

import (
	"context"
	"encoding/base64"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/events"
)

func TestHandleExtractEvent(t *testing.T) {
	s := NewServer(config.DefaultConfig(), "/tmp/config.json", nil)
	call := func(body string) *httptest.ResponseRecorder {
		rec := httptest.NewRecorder()
		s.handleExtractEvent(rec, httptest.NewRequest("POST", "/api/events/extract", strings.NewReader(body)))
		return rec
	}
	if rec := call(`{"text":"x"}`); rec.Code != http.StatusServiceUnavailable {
		t.Fatalf("no provider: %d", rec.Code)
	}
	var seen time.Time
	s.SetEventExtractor(func(_ context.Context, text, _ string, now time.Time) (events.Event, error) {
		seen = now
		return events.Event{IsEvent: true, Title: "T", Start: "2026-12-20T20:00"}, nil
	})
	rec := call(`{"text":"ticket","now":"2026-12-16T12:00"}`)
	if rec.Code != 200 || !strings.Contains(rec.Body.String(), `"is_event":true`) || seen.Day() != 16 {
		t.Fatalf("%d %s %v", rec.Code, rec.Body.String(), seen)
	}
}

func TestExtractReadsAnSharedTextFile(t *testing.T) {
	s := NewServer(config.DefaultConfig(), "/tmp/config.json", nil)
	s.SetEventExtractor(func(_ context.Context, text, image string, _ time.Time) (events.Event, error) {
		if image != "" || !strings.Contains(text, "Dentist Sunday 10:00") {
			t.Errorf("text=%q image=%q", text, image)
		}
		return events.Event{IsEvent: true, Title: "Dentist"}, nil
	})
	body := `{"file":"` + base64.StdEncoding.EncodeToString([]byte("Dentist Sunday 10:00")) + `","file_name":"note.txt","file_mime":"text/plain"}`
	rec := httptest.NewRecorder()
	s.handleExtractEvent(rec, httptest.NewRequest("POST", "/api/events/extract", strings.NewReader(body)))
	if rec.Code != 200 || !strings.Contains(rec.Body.String(), "Dentist") {
		t.Fatal(rec.Code, rec.Body.String())
	}
}
