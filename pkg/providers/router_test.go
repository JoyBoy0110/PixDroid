package providers

import (
	"context"
	"errors"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestRouterSendsPicturesOnlyToVisionModels(t *testing.T) {
	gen := &fakeLLM{name: "general"}
	r := &Router{general: newTestManager(false, gen)}
	pic := []Message{{Role: "user", Media: []string{"data:image/png;base64,AA"}}}
	if _, err := r.Chat(context.Background(), pic, nil, "m", nil); !errors.Is(err, ErrNoVisionModel) || gen.calls != 0 {
		t.Fatalf("a picture must not reach a model that is not marked vision: %v", err)
	}
	later := append(pic, Message{Role: "assistant", Content: "x"}, Message{Role: "user", Content: "hello"})
	if resp, err := r.Chat(context.Background(), later, nil, "m", nil); err != nil || resp.Content != "general" {
		t.Fatalf("a text follow-up must still be answered: %v %v", resp, err)
	}
	r.seeing = newTestManager(true, &fakeLLM{name: "busy", err: errors.New("HTTP 429 rate limit")}, &fakeLLM{name: "seeing"})
	if resp, err := r.Chat(context.Background(), pic, nil, "m", nil); err != nil || resp.Content != "seeing" {
		t.Fatalf("%v %v", resp, err)
	}
}

func TestSeeingConfigTakesOnlyKeyedVisionModels(t *testing.T) {
	cfg := &config.Config{}
	cfg.Models.Profiles = []config.ModelProfile{
		{Name: "text", Model: "a", APIKey: "k"},
		{Name: "nokey", Model: "b", Vision: true},
		{Name: "off", Model: "c", APIKey: "k", Vision: true, Disabled: true},
		{Name: "sees", Model: "d", APIKey: "k", Vision: true},
		{Name: "old", Model: "e", APIKey: "k", VisionModel: "e-v"},
	}
	got := seeingConfig(cfg).Models.Profiles
	if len(got) != 2 || got[0].Name != "sees" || got[1].Model != "e-v" {
		t.Fatalf("%+v", got)
	}
}
