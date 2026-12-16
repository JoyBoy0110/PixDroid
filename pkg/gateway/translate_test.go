package gateway

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestHandleTranslate(t *testing.T) {
	s := NewServer(config.DefaultConfig(), "/tmp/config.json", nil)
	call := func(body string) *httptest.ResponseRecorder {
		rec := httptest.NewRecorder()
		s.handleTranslate(rec, httptest.NewRequest("POST", "/api/translate", strings.NewReader(body)))
		return rec
	}
	if rec := call(`{"text":"hi","to":"Hebrew"}`); rec.Code != http.StatusServiceUnavailable {
		t.Fatalf("no provider: %d", rec.Code)
	}
	s.SetTranslator(func(_ context.Context, text, from, to string) (string, error) { return text + ">" + to, nil })
	rec := call(`{"text":"hi","to":"Hebrew"}`)
	if rec.Code != 200 || !strings.Contains(rec.Body.String(), `hi\u003eHebrew`) {
		t.Fatalf("%d %s", rec.Code, rec.Body.String())
	}
	if rec := call(`nope`); rec.Code != http.StatusBadRequest {
		t.Fatalf("bad json: %d", rec.Code)
	}
}
