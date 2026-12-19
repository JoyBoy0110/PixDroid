package events

import (
	"context"
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

func TestParseAcceptsFencedJSON(t *testing.T) {
	e, err := Parse("```json\n{\"is_event\":true,\"title\":\"Concert\",\"start\":\"2026-12-20T20:00\",\"end\":\"\",\"location\":\"Tel Aviv\"}\n```")
	if err != nil || !e.IsEvent || e.Title != "Concert" || e.Location != "Tel Aviv" {
		t.Fatalf("%+v %v", e, err)
	}
}

func TestParseRejectsBadDateOrTitle(t *testing.T) {
	for _, in := range []string{
		`{"is_event":true,"title":"x","start":"tomorrow"}`,
		`{"is_event":true,"title":"","start":"2026-12-20T20:00"}`,
	} {
		e, err := Parse(in)
		if err != nil || e.IsEvent {
			t.Fatalf("%s -> %+v %v", in, e, err)
		}
	}
	if _, err := Parse("no json"); err == nil {
		t.Fatal("expected error")
	}
}

func TestPromptHasToday(t *testing.T) {
	p := Prompt(time.Date(2026, 12, 16, 12, 0, 0, 0, time.UTC))
	if !strings.Contains(p, "2026-12-16") || !strings.Contains(p, "Wednesday") {
		t.Fatal(p)
	}
}

func TestExtractImageSendsThePictureAndReadsTheEvent(t *testing.T) {
	p := &visionProvider{reply: `{"is_event":true,"title":"Avengers: Doomsday","start":"2026-12-18T21:00","end":"","location":"Cinema City Rishon LeZion","details":"Hall 13, row 14, seat 1"}`}
	e, err := ExtractImage(context.Background(), p, "m", "data:image/jpeg;base64,AAAA", "", time.Date(2026, 12, 18, 16, 0, 0, 0, time.UTC))
	if err != nil || !e.IsEvent || e.Details != "Hall 13, row 14, seat 1" {
		t.Fatalf("%+v %v", e, err)
	}
	if len(p.media) != 1 || p.media[0] != "data:image/jpeg;base64,AAAA" {
		t.Fatalf("picture not sent: %v", p.media)
	}
	if _, err := ExtractImage(context.Background(), p, "m", "not an image", "", time.Now()); err == nil {
		t.Fatal("expected an error for a non-image")
	}
}

type visionProvider struct {
	reply string
	media []string
}

func (v *visionProvider) Chat(_ context.Context, msgs []providers.Message, _ []providers.ToolDefinition, _ string, _ map[string]interface{}) (*providers.LLMResponse, error) {
	for _, m := range msgs {
		v.media = append(v.media, m.Media...)
	}
	return &providers.LLMResponse{Content: v.reply}, nil
}

func (v *visionProvider) GetDefaultModel() string { return "m" }
