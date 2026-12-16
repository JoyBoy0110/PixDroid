package tools

import "testing"

func TestMediaPlayPauseMode(t *testing.T) {
	p, err := validateMediaParams("media_play_pause", map[string]interface{}{"mode": "play"})
	if err != nil || p["mode"] != "play" {
		t.Fatalf("p=%v err=%v", p, err)
	}
	if _, err := validateMediaParams("media_play_pause", map[string]interface{}{"mode": "bogus"}); err == nil {
		t.Fatal("expected error for bad mode")
	}
	if p, err := validateMediaParams("media_play_pause", nil); err != nil || len(p) != 0 {
		t.Fatalf("default should have no params: %v %v", p, err)
	}
}
