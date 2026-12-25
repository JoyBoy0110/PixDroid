package tools

import "testing"

func TestDailyBriefFlagReachesPhone(t *testing.T) {
	p, err := validateNotificationsParams("read_notifications", map[string]interface{}{"brief": true})
	if err != nil || p["brief"] != true {
		t.Fatalf("brief flag dropped: %v %v", p, err)
	}
	p, _ = validateNotificationsParams("read_notifications", nil)
	if _, ok := p["brief"]; ok {
		t.Fatalf("brief set without being asked: %v", p)
	}
}
