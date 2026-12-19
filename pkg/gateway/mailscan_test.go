package gateway

import (
	"context"
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/events"
	"github.com/JoyBoy0110/pixdroid/pkg/mail"
)

func TestScanOneMailReadsTextDocumentsAndPictures(t *testing.T) {
	s := NewServer(config.DefaultConfig(), "/tmp/config.json", nil)
	var texts, images []string
	s.SetEventExtractor(func(_ context.Context, text, image string, _ time.Time) (events.Event, error) {
		if image != "" {
			images = append(images, image)
			return events.Event{IsEvent: true, Title: "Movie screening", Start: "2026-12-18T21:00"}, nil
		}
		texts = append(texts, text)
		return events.Event{IsEvent: false}, nil
	})
	pic := make([]byte, 6000)
	f := &mail.Full{
		Summary: mail.Summary{From: "tickets@cinema.example", Subject: "Your tickets"},
		Text:    "Enjoy the film!",
		Attachments: []mail.Attachment{
			{Name: "ticket.png", Type: "image/png", Data: pic},
			{Name: "logo.png", Type: "image/png", Data: []byte{1, 2, 3}}, // too small: a tracker/logo
			{Name: "terms.txt", Type: "text/plain", Data: []byte("Hall 13 row 14")},
		},
	}
	got := s.scanOneMail(context.Background(), f, time.Now())
	if len(got) != 1 || got[0].Title != "Movie screening" {
		t.Fatalf("%+v", got)
	}
	if len(images) != 1 || len(texts) != 1 || !strings.Contains(texts[0], "Enjoy the film!") || !strings.Contains(texts[0], "Hall 13 row 14") {
		t.Fatalf("texts=%v images=%d", texts, len(images))
	}
}
