package agent

import (
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

type fakeModels struct{ list []providers.ModelStatus }

func (f *fakeModels) Status() []providers.ModelStatus { return f.list }
func (f *fakeModels) Next() (providers.ModelStatus, error) {
	for i := range f.list {
		if f.list[i].Active {
			f.list[i].Active = false
			f.list[(i+1)%len(f.list)].Active = true
			return f.list[(i+1)%len(f.list)], nil
		}
	}
	return providers.ModelStatus{}, nil
}

func TestModelReply(t *testing.T) {
	f := &fakeModels{list: []providers.ModelStatus{
		{Name: "Groq", Model: "openai/gpt-oss-120b", Active: true},
		{Name: "Gemini", Model: "gemini-4", Active: false},
	}}
	got, ok := modelReply(f, "Which model are you?")
	if !ok || got != "Active model: Groq (openai/gpt-oss-120b). Also saved: Gemini (gemini-4)." {
		t.Fatalf("which: %q %v", got, ok)
	}
	got, ok = modelReply(f, "switch model")
	if !ok || got != "Switched to Gemini (gemini-4)." {
		t.Fatalf("switch: %q %v", got, ok)
	}
	if _, ok := modelReply(f, "write a long essay about which model of car is best for families on a budget"); ok {
		t.Fatal("long chat must go to the LLM")
	}
	if _, ok := modelReply(f, "1+1"); ok {
		t.Fatal("unrelated text")
	}
}
