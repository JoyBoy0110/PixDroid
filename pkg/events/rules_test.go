package events

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

var thu = time.Date(2026, 12, 17, 20, 54, 0, 0, time.Local)

func TestRulesSelfSentMeetingMail(t *testing.T) {
	e := Rules("From: Gmail\nSubject: Naor\nYou need to come to a meeting with me tomorrow at 5 pm", thu)
	if !e.IsEvent || e.Start != "2026-12-18T17:00" || e.End != "2026-12-18T18:00" || e.Title != "Meeting" || e.AllDay {
		t.Fatalf("%+v", e)
	}
}

func TestRulesHebrewCinemaTicket(t *testing.T) {
	txt := "סינמה סיטי ראשל\"צ\nסרט: הנוקמים: עלייתו של ד\"ר דום\nיום שישי 18/12/2026 21:00\nאולם 13\nשורה 14\nמושב 1\nמספר הזמנה: 92463-48587-50094"
	e := Rules(txt, thu)
	if !e.IsEvent || e.Start != "2026-12-18T21:00" || e.Title != "הנוקמים: עלייתו של ד\"ר דום" {
		t.Fatalf("%+v", e)
	}
	if e.Location == "" || e.Details == "" {
		t.Fatalf("missing location/details: %+v", e)
	}
}

func TestRulesHebrewTomorrowAndNoDate(t *testing.T) {
	e := Rules("פגישה מחר בשעה 17:00", thu)
	if !e.IsEvent || e.Start != "2026-12-18T17:00" || e.Title != "פגישה" {
		t.Fatalf("%+v", e)
	}
	if Rules("Your order has shipped, thanks", thu).IsEvent {
		t.Fatal("no date must not be an event")
	}
	if d := Rules("Dinner on 24/12/2026", thu); !d.AllDay || d.Start != "2026-12-24T00:00" {
		t.Fatalf("%+v", d)
	}
}

type failing struct{ providers.LLMProvider }

func (failing) Chat(context.Context, []providers.Message, []providers.ToolDefinition, string, map[string]interface{}) (*providers.LLMResponse, error) {
	return nil, errors.New("429 rate limited")
}

func TestExtractFallsBackToRulesWhenModelFails(t *testing.T) {
	e, err := Extract(context.Background(), failing{}, "m", "meeting tomorrow at 5 pm", thu)
	if err != nil || !e.IsEvent || e.Start != "2026-12-18T17:00" {
		t.Fatalf("%+v %v", e, err)
	}
}
