package gateway

import (
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/routines"
)

func TestRoutinesEndpoints(t *testing.T) {
	s := NewServer(config.DefaultConfig(), "/tmp/config.json", nil)
	s.SetRoutines(routines.NewStore(t.TempDir()))
	put := func(body string) *httptest.ResponseRecorder {
		rec := httptest.NewRecorder()
		s.handlePutRoutines(rec, httptest.NewRequest("PUT", "/api/routines", strings.NewReader(body)))
		return rec
	}
	if rec := put(`[{"name":"Good night","instructions":"set alarm 07:00"}]`); rec.Code != 200 || !strings.Contains(rec.Body.String(), "Good night") {
		t.Fatalf("%d %s", rec.Code, rec.Body.String())
	}
	if rec := put(`[{"name":"","instructions":"x"}]`); rec.Code != 400 {
		t.Fatalf("invalid should be 400, got %d", rec.Code)
	}
	rec := httptest.NewRecorder()
	s.handleGetRoutines(rec, httptest.NewRequest("GET", "/api/routines", nil))
	if !strings.Contains(rec.Body.String(), "Good night") {
		t.Fatal(rec.Body.String())
	}
}
