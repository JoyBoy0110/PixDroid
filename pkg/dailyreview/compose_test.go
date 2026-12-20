package dailyreview

import (
	"context"
	"errors"
	"strings"
	"sync"
	"testing"
	"time"
)

type fakeTools struct {
	mu    sync.Mutex
	calls []string
	data  map[string]string
}

func (f *fakeTools) exec(_ context.Context, tool string, args map[string]interface{}) (string, error) {
	key := tool
	if a, ok := args["action"].(string); ok {
		key = tool + ":" + a
	}
	f.mu.Lock()
	f.calls = append(f.calls, key)
	f.mu.Unlock()
	if d, ok := f.data[key]; ok {
		if d == "ERR" {
			return "", errors.New("boom")
		}
		return d, nil
	}
	return "", errors.New("unexpected " + key)
}

func TestComposeRunsEachSectionWithItsOwnToolAndJoinsInOrder(t *testing.T) {
	ft := &fakeTools{data: map[string]string{
		"android:query_events":         "Events found: 1\n--- Title: Dentist Start: 2026-12-20T10:00:00",
		"android:read_notifications":   "No notifications",
		"android:get_current_location": "Latitude: 31.87\nLongitude: 34.74\n",
		"weather":                      "17° partly cloudy",
	}}
	var writes int
	var mu sync.Mutex
	in := ComposeInput{
		Sections: []string{SectionCalendar, SectionNotifications, SectionWeather},
		Now:      time.Date(2026, 12, 20, 7, 50, 0, 0, time.UTC),
		Exec:     ft.exec,
		Write: func(_ context.Context, sys, user string) (string, error) {
			mu.Lock()
			writes++
			mu.Unlock()
			switch {
			case strings.Contains(user, "Section: Weather"):
				return "- 17° and partly cloudy", nil
			case strings.Contains(user, "Section: Today's calendar"):
				return "- 10:00 Dentist", nil
			}
			return "Good morning. Dentist at 10:00.", nil // the greeting
		},
	}
	got := Compose(context.Background(), in)
	want := "Good morning. Dentist at 10:00.\n\n## ☀️ Weather\n- 17° and partly cloudy\n\n## 📅 Today\n- 10:00 Dentist\n\n## 🔔 Notifications\n- No new notifications."
	if got != want {
		t.Fatalf("got:\n%s\nwant:\n%s", got, want)
	}
	if writes != 3 { // weather, calendar, greeting; the empty notifications needed no model
		t.Fatalf("writes=%d", writes)
	}
	for _, need := range []string{"android:query_events", "android:read_notifications", "android:get_current_location", "weather"} {
		found := false
		for _, c := range ft.calls {
			found = found || c == need
		}
		if !found {
			t.Errorf("tool %s was not called: %v", need, ft.calls)
		}
	}
}

func TestComposeSurvivesBrokenSourcesAndModel(t *testing.T) {
	ft := &fakeTools{data: map[string]string{"android:query_events": "ERR", "android:get_current_location": "ERR"}}
	in := ComposeInput{
		Sections: []string{SectionCalendar, SectionWeather}, City: "",
		Now:   time.Date(2026, 12, 20, 15, 0, 0, 0, time.UTC),
		Exec:  ft.exec,
		Write: func(context.Context, string, string) (string, error) { return "", errors.New("down") },
	}
	got := Compose(context.Background(), in)
	if !strings.HasPrefix(got, "Good afternoon.") || !strings.Contains(got, "## 📅 Today\n- Today's calendar is not available right now.") || !strings.Contains(got, "## ☀️ Weather\n- Weather is not available right now.") {
		t.Fatal(got)
	}
}

func TestWeatherFallsBackToTheCity(t *testing.T) {
	ft := &fakeTools{data: map[string]string{"android:get_current_location": "ERR", "weather": "20° clear"}}
	in := ComposeInput{Sections: []string{SectionWeather}, City: "Yavne", Now: time.Now(), Exec: ft.exec,
		Write: func(context.Context, string, string) (string, error) { return "- 20° clear", nil }}
	if got := Compose(context.Background(), in); !strings.Contains(got, "- 20° clear") {
		t.Fatal(got)
	}
}

func TestParseLatLon(t *testing.T) {
	if lat, lon, ok := parseLatLon("Latitude: 31.87\nLongitude: 34.74\nAccuracy: 10m"); !ok || lat != 31.87 || lon != 34.74 {
		t.Fatal(lat, lon, ok)
	}
	if _, _, ok := parseLatLon("Could not determine location"); ok {
		t.Fatal("should fail")
	}
}
