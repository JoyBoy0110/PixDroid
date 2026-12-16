package gateway

import (
	"fmt"
	"net/http"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/debuglog"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

func writeText(w http.ResponseWriter, s string) {
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	_, _ = w.Write([]byte(s))
}

// GET /api/debug/log — the recent agent trail (model offers, tool calls, results, errors).
func (s *Server) handleDebugLog(w http.ResponseWriter, r *http.Request) {
	txt := debuglog.Default.Text()
	if txt == "" {
		txt = "(empty: send a message, then refresh)\n"
	}
	writeText(w, txt)
}

// GET /api/debug/tools — what the backend will offer the model, from the saved config.
func (s *Server) handleDebugTools(w http.ResponseWriter, r *http.Request) {
	s.cfg.RLock()
	defer s.cfg.RUnlock()
	var b strings.Builder
	fmt.Fprintf(&b, "model: %s\n", s.cfg.LLM.Model)
	fmt.Fprintf(&b, "config version: %d\n", s.cfg.Version)
	b.WriteString("\n")
	b.WriteString(tools.DescribeAndroidConfig(s.cfg.Tools.Android, "main"))
	writeText(w, b.String())
}

// POST /api/debug/clear — empties the trail.
func (s *Server) handleDebugClear(w http.ResponseWriter, r *http.Request) {
	debuglog.Default.Clear()
	writeText(w, "cleared\n")
}
