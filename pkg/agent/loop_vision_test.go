package agent

import (
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

func TestModelForUsesVisionOnlyWithImages(t *testing.T) {
	al := &AgentLoop{model: "text", visionModel: "vis"}
	plain := []providers.Message{{Role: "user", Content: "hi"}}
	img := []providers.Message{{Role: "user", Content: "look", Media: []string{"data:image/png;base64,AA"}}}
	if got := al.modelFor(plain); got != "text" {
		t.Fatalf("plain: %s", got)
	}
	if got := al.modelFor(img); got != "vis" {
		t.Fatalf("image: %s", got)
	}
	al.visionModel = ""
	if got := al.modelFor(img); got != "text" {
		t.Fatalf("no vision model: %s", got)
	}
}
