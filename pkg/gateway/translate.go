package gateway

import (
	"encoding/json"
	"net/http"
)

type translateRequest struct {
	Text string `json:"text"`
	From string `json:"from"`
	To   string `json:"to"`
}

// POST /api/translate {"text","from","to"} → {"translation"}. from may be empty or "auto".
func (s *Server) handleTranslate(w http.ResponseWriter, r *http.Request) {
	var req translateRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&req); err != nil {
		http.Error(w, `{"error":"invalid JSON"}`, http.StatusBadRequest)
		return
	}
	if s.translator == nil {
		http.Error(w, `{"error":"no LLM provider is configured"}`, http.StatusServiceUnavailable)
		return
	}
	out, err := s.translator(r.Context(), req.Text, req.From, req.To)
	w.Header().Set("Content-Type", "application/json")
	if err != nil {
		w.WriteHeader(http.StatusBadGateway)
		_ = json.NewEncoder(w).Encode(map[string]string{"error": err.Error()})
		return
	}
	_ = json.NewEncoder(w).Encode(map[string]string{"translation": out})
}
