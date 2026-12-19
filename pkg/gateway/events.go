package gateway

import (
	"encoding/base64"
	"encoding/json"
	"net/http"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/docread"
)

type extractRequest struct {
	Text string `json:"text"`
	// Image is an optional picture as a data URL; the model reads the event from it.
	Image string `json:"image,omitempty"`
	// File is an optional document (PDF, Word, text, calendar invite, picture) as base64, with its name and type.
	File     string `json:"file,omitempty"`
	FileName string `json:"file_name,omitempty"`
	FileMime string `json:"file_mime,omitempty"`
	// Now is the phone's local time, "2006-01-02T15:04"; the server clock is used if it is missing.
	Now string `json:"now"`
}

// POST /api/events/extract {"text","now"} → {"is_event","title","start","end","location","all_day"}.
func (s *Server) handleExtractEvent(w http.ResponseWriter, r *http.Request) {
	var req extractRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<20)).Decode(&req); err != nil {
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
	if req.File != "" {
		data, err := base64.StdEncoding.DecodeString(req.File)
		if err != nil {
			http.Error(w, `{"error":"invalid file"}`, http.StatusBadRequest)
			return
		}
		if docread.IsImage(req.FileName, req.FileMime) {
			mt := req.FileMime
			if !strings.HasPrefix(mt, "image/") {
				mt = "image/jpeg"
			}
			req.Image = "data:" + mt + ";base64," + req.File
		} else {
			text, err := docread.Text(req.FileName, req.FileMime, data)
			if err != nil {
				w.Header().Set("Content-Type", "application/json")
				w.WriteHeader(http.StatusUnprocessableEntity)
				_ = json.NewEncoder(w).Encode(map[string]string{"error": err.Error()})
				return
			}
			req.Text = strings.TrimSpace(req.Text + "\n" + text)
		}
	}
	ev, err := s.extractor(r.Context(), req.Text, req.Image, now)
	w.Header().Set("Content-Type", "application/json")
	if err != nil {
		w.WriteHeader(http.StatusBadGateway)
		_ = json.NewEncoder(w).Encode(map[string]string{"error": err.Error()})
		return
	}
	_ = json.NewEncoder(w).Encode(ev)
}
