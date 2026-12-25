package gateway

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/docread"
	"github.com/JoyBoy0110/pixdroid/pkg/events"
	"github.com/JoyBoy0110/pixdroid/pkg/mail"
)

type mailScanRequest struct {
	// SinceUID is the newest mail already handled; 0 means "just remember where the mailbox is now".
	SinceUID int    `json:"since_uid"`
	Now      string `json:"now"`
}

type mailScanResponse struct {
	Events   []events.Event `json:"events"`
	MaxUID   int            `json:"max_uid"`
	Scanned  int            `json:"scanned"`
	Baseline bool           `json:"baseline,omitempty"`
}

const (
	scanMaxMails       = 8
	scanMaxAttachments = 3
	scanMaxImageBytes  = 5 << 20
)

// POST /api/mail/scan {"since_uid","now"}: opens every NEW mail of the saved account in full (text, documents,
// pictures), asks the model whether it holds an event, and returns the events found.
func (s *Server) handleMailScan(w http.ResponseWriter, r *http.Request) {
	var req mailScanRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&req); err != nil {
		writeJSONError(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	s.cfg.RLock()
	acct := s.cfg.Email
	s.cfg.RUnlock()
	if !acct.Configured() {
		writeJSONError(w, http.StatusConflict, "no mail account is set up")
		return
	}
	if s.extractor == nil {
		writeJSONError(w, http.StatusServiceUnavailable, "no LLM provider is configured")
		return
	}
	now := time.Now()
	if t, err := time.ParseInLocation("2006-01-02T15:04", req.Now, time.Local); err == nil {
		now = t
	}
	list, err := mail.Recent(acct, mail.ReadOptions{Days: 2, Limit: 30})
	if err != nil {
		writeJSONError(w, http.StatusBadGateway, err.Error())
		return
	}
	resp := mailScanResponse{Events: []events.Event{}}
	for _, m := range list {
		if m.UID > resp.MaxUID {
			resp.MaxUID = m.UID
		}
	}
	if req.SinceUID <= 0 {
		resp.Baseline = true
		writeJSON(w, http.StatusOK, resp)
		return
	}
	var fresh []mail.Summary
	for _, m := range list { // newest first
		if m.UID > req.SinceUID {
			fresh = append(fresh, m)
		}
	}
	// Over the limit: take the oldest and only move the mark that far, so the rest come next time.
	if len(fresh) > scanMaxMails {
		fresh = fresh[len(fresh)-scanMaxMails:]
		resp.MaxUID = fresh[0].UID
	}
	seen := map[string]bool{}
	add := func(ev events.Event) {
		k := strings.ToLower(ev.Title + "|" + ev.Start)
		if ev.IsEvent && !seen[k] {
			seen[k] = true
			resp.Events = append(resp.Events, ev)
		}
	}
	for _, m := range fresh {
		f, err := mail.Get(acct, m.UID)
		if err != nil {
			continue
		}
		resp.Scanned++
		for _, ev := range s.scanOneMail(r.Context(), f, now) {
			add(ev)
		}
	}
	writeJSON(w, http.StatusOK, resp)
}

// scanOneMail asks for the event in the mail text plus its readable documents, and in each picture.
func (s *Server) scanOneMail(ctx context.Context, f *mail.Full, now time.Time) []events.Event {
	var out []events.Event
	text := fmt.Sprintf("From: %s\nSubject: %s\nDate: %s\n\n%s", f.From, f.Subject, f.Date.Format("Mon 2 Jan 2006 15:04"), f.Text)
	var images []string
	docs := ""
	n := 0
	for _, a := range f.Attachments {
		if n >= scanMaxAttachments {
			break
		}
		if docread.IsImage(a.Name, a.Type) {
			if len(a.Data) <= scanMaxImageBytes && len(a.Data) > 4096 { // tiny images are logos and trackers
				mt := a.Type
				if !strings.HasPrefix(mt, "image/") {
					mt = "image/jpeg"
				}
				images = append(images, "data:"+mt+";base64,"+base64.StdEncoding.EncodeToString(a.Data))
				n++
			}
			continue
		}
		if t, err := docread.Text(a.Name, a.Type, a.Data); err == nil {
			if r := []rune(t); len(r) > 2000 {
				t = string(r[:2000])
			}
			docs += "[Attachment " + a.Name + "]\n" + t + "\n\n"
			n++
		}
	}
	// Documents go before the body: only the start of the text is read, and the ticket is in the file.
	if docs != "" {
		head, body, _ := strings.Cut(text, "\n\n")
		text = head + "\n\n" + docs + body
	}
	if ev, err := s.extractor(ctx, text, "", now); err == nil && ev.IsEvent {
		out = append(out, ev)
	}
	for _, img := range images {
		if ev, err := s.extractor(ctx, "Subject: "+f.Subject, img, now); err == nil && ev.IsEvent {
			out = append(out, ev)
		}
	}
	return out
}
