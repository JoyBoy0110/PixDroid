package gateway

import (
	"encoding/json"
	"net/http"

	"github.com/JoyBoy0110/pixdroid/pkg/routines"
)

// GET /api/routines → [{"name","phrases","instructions","time"}].
func (s *Server) handleGetRoutines(w http.ResponseWriter, r *http.Request) {
	list := []routines.Routine{}
	if s.routines != nil {
		list = s.routines.List()
	}
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(list)
}

// PUT /api/routines replaces the whole list.
func (s *Server) handlePutRoutines(w http.ResponseWriter, r *http.Request) {
	if s.routines == nil {
		http.Error(w, `{"error":"routines are not available"}`, http.StatusServiceUnavailable)
		return
	}
	var list []routines.Routine
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 256<<10)).Decode(&list); err != nil {
		http.Error(w, `{"error":"invalid JSON"}`, http.StatusBadRequest)
		return
	}
	if err := s.routines.Save(list); err != nil {
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(http.StatusBadRequest)
		_ = json.NewEncoder(w).Encode(map[string]string{"error": err.Error()})
		return
	}
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(s.routines.List())
}
