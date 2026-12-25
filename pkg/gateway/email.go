package gateway

import (
	"encoding/json"
	"net/http"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/mail"
)

type emailView struct {
	Host       string `json:"host"`
	Port       int    `json:"port"`
	Username   string `json:"username"`
	From       string `json:"from"`
	Configured bool   `json:"configured"`
	Google     bool   `json:"google"`
}

func (s *Server) emailView() emailView {
	s.cfg.RLock()
	defer s.cfg.RUnlock()
	e := s.cfg.Email
	return emailView{Host: e.Host, Port: e.Port, Username: e.Username, From: e.From, Configured: e.Configured(), Google: e.Google}
}

// GET /api/email → the saved mail account without its password.
func (s *Server) handleGetEmail(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, s.emailView())
}

// PUT /api/email {host, port, username, password, from}. A blank password keeps the saved one.
// No restart is needed: the send_email tool reads the live config.
func (s *Server) handlePutEmail(w http.ResponseWriter, r *http.Request) {
	var in config.EmailConfig
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&in); err != nil {
		writeJSONError(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	in.Host = strings.TrimSpace(in.Host)
	in.Username = strings.TrimSpace(in.Username)
	in.From = strings.TrimSpace(in.From)
	// App passwords are shown with spaces ("abcd efgh ..."); the server wants them without.
	in.Password = strings.ReplaceAll(in.Password, " ", "")
	if in.Port < 0 || in.Port > 65535 {
		writeJSONError(w, http.StatusBadRequest, "invalid port")
		return
	}
	if in.Google {
		in.Host, in.Port, in.Password = "smtp.gmail.com", 587, ""
	}
	s.cfg.Lock()
	next := copyConfig(s.cfg)
	if in.Password == "" && !in.Google {
		in.Password = next.Email.Password
	}
	if in.Host != "" && in.Username == "" {
		s.cfg.Unlock()
		writeJSONError(w, http.StatusBadRequest, "email address (username) required")
		return
	}
	next.Email = in
	err := config.SaveConfigLocked(s.configPath, next)
	if err == nil {
		s.cfg.CopyFrom(next)
	}
	s.cfg.Unlock()
	if err != nil {
		writeJSONError(w, http.StatusInternalServerError, "failed to save: "+err.Error())
		return
	}
	writeJSON(w, http.StatusOK, s.emailView())
}

// POST /api/email/test {"to": "..."} sends a short test mail so the user knows it works.
func (s *Server) handleTestEmail(w http.ResponseWriter, r *http.Request) {
	var in struct {
		To string `json:"to"`
	}
	_ = json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in)
	s.cfg.RLock()
	acct := s.cfg.Email
	s.cfg.RUnlock()
	to := strings.TrimSpace(in.To)
	if to == "" {
		to = acct.Username
	}
	rcpt, err := mail.ParseAddresses(to)
	if err != nil {
		writeJSONError(w, http.StatusBadRequest, err.Error())
		return
	}
	if err := mail.Send(acct, mail.Message{To: rcpt, Subject: "PixDroid test", Body: "If you can read this, PixDroid can send email for you."}); err != nil {
		writeJSONError(w, http.StatusBadGateway, err.Error())
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": "sent", "to": rcpt[0]})
}
