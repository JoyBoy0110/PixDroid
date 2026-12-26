package providers

import (
	"context"
	"errors"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestRouterSendsPicturesOnlyToTheSeparateVisionSet(t *testing.T) {
	gen := &fakeLLM{name: "general"}
	vis1 := &fakeLLM{name: "vision1", err: errors.New("HTTP 429 rate limit")}
	vis2 := &fakeLLM{name: "vision2"}
	r := &Router{general: newTestManager(true, gen), vision: newTestManager(true, vis1, vis2)}
	pic := []Message{{Role: "user", Content: "what is this", Media: []string{"data:image/png;base64,AA"}}}
	text := []Message{{Role: "user", Content: "hello"}}

	resp, err := r.Chat(context.Background(), pic, nil, "general-model", nil)
	if err != nil || resp.Content != "vision2" {
		t.Fatalf("a picture should use the vision set and swap inside it: %v %v", resp, err)
	}
	if gen.calls != 0 {
		t.Fatal("the general model must not see picture turns when a vision set is saved")
	}
	resp, err = r.Chat(context.Background(), text, nil, "general-model", nil)
	if err != nil || resp.Content != "general" || vis2.calls != 1 {
		t.Fatalf("text should use the general set only: %v %v (vision2 calls=%d)", resp, err, vis2.calls)
	}
}

func TestRouterWithoutVisionSetUsesOnlyGeneralVisionModels(t *testing.T) {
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
	r.seeing = newTestManager(false, &fakeLLM{name: "seeing"})
	if resp, err := r.Chat(context.Background(), pic, nil, "m", nil); err != nil || resp.Content != "seeing" {
		t.Fatalf("%v %v", resp, err)
	}
	if err := r.VisionSetActive("x"); err == nil {
		t.Fatal("no vision set: switching must fail")
	}
}

func TestVisionConfigIsIndependentOfTheGeneralModels(t *testing.T) {
	cfg := &config.Config{}
	cfg.Models.Profiles = []config.ModelProfile{{Name: "chat", Model: "gpt-oss-120b"}}
	cfg.Vision = config.ModelsConfig{Profiles: []config.ModelProfile{{Name: "gemini", Model: "gemini-flash", APIKey: "k", BaseURL: "https://x"}}, Active: "gemini"}
	v := visionConfig(cfg)
	if len(v.Models.Profiles) != 1 || v.Models.Profiles[0].Name != "gemini" || v.Models.Active != "gemini" {
		t.Fatalf("%+v", v.Models)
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
