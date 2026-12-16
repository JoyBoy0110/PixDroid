package gateway

import (
	"encoding/json"
	"net/http"
	"time"
)

type extractRequest struct {
	Text string `json:"text"`
	// Now is the phone's local time, "2006-01-02T15:04"; the server clock is used if it is missing.
	Now string `json:"now"`
}

// POST /api/events/extract {"text","now"} → {"is_event","title","start","end","location","all_day"}.
func (s *Server) handleExtractEvent(w http.ResponseWriter, r *http.Request) {
	var req extractRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&req); err != nil {
		http.Error(w, `{"error":"invalid JSON"}`, http.StatusBadRequest)
		return
	}
	if s.extractor == nil {
		http.Error(w, `{"error":"no LLM provider is configured"}`, http.StatusServiceUnavailable)
		return
	}
	now := time.Now()
	if t, err := time.ParseInLocation("2006-01-02T15:04", req.Now, time.Local); err == nil {
		now = t
	}
	ev, err := s.extractor(r.Context(), req.Text, now)
	w.Header().Set("Content-Type", "application/json")
	if err != nil {
		w.WriteHeader(http.StatusBadGateway)
		_ = json.NewEncoder(w).Encode(map[string]string{"error": err.Error()})
		return
	}
	_ = json.NewEncoder(w).Encode(ev)
}
