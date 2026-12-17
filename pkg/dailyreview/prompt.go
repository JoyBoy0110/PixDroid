package dailyreview

import (
	"fmt"
	"strings"
)

// Section names accepted in the config.
const (
	SectionCalendar      = "calendar"
	SectionNotifications = "notifications"
	SectionMemory        = "memory"
	SectionWeather       = "weather"
	SectionNowPlaying    = "now_playing"
)

var defaultSections = []string{SectionCalendar, SectionNotifications, SectionMemory, SectionWeather}

// ParseSections turns "calendar, weather" into a validated, de-duplicated list in canonical order.
// An empty or fully invalid value yields the default set.
func ParseSections(csv string) []string {
	want := map[string]bool{}
	for _, p := range strings.Split(csv, ",") {
		want[strings.ToLower(strings.TrimSpace(p))] = true
	}
	var out []string
	for _, s := range []string{SectionCalendar, SectionNotifications, SectionMemory, SectionWeather, SectionNowPlaying} {
		if want[s] {
			out = append(out, s)
		}
	}
	if len(out) == 0 {
		return append([]string(nil), defaultSections...)
	}
	return out
}

func wordBudget(length string) (int, string) {
	switch strings.ToLower(strings.TrimSpace(length)) {
	case "short":
		return 70, "very short: a few bullet lines"
	case "detailed":
		return 300, "detailed but organised under small headings"
	default:
		return 150, "concise"
	}
}

// BuildPrompt builds the review prompt. A non-empty custom prompt wins over everything else.
func BuildPrompt(custom, sectionsCSV, length, city string) string {
	if strings.TrimSpace(custom) != "" {
		return custom
	}
	words, style := wordBudget(length)
	var steps []string
	add := func(s string) { steps = append(steps, fmt.Sprintf("%d. %s", len(steps)+1, s)) }
	for _, sec := range ParseSections(sectionsCSV) {
		switch sec {
		case SectionCalendar:
			add("Today's calendar: list today's events in time order and point out conflicts or long gaps.")
		case SectionNotifications:
			add("Notifications: read notifications from roughly the last 12 hours and mention only what matters, grouped by app. Skip ads and chatter.")
		case SectionMemory:
			add("Reminders: check long-term memory for anything due or relevant today.")
		case SectionWeather:
			fallback := "If the location is unavailable, say so in one line."
			if strings.TrimSpace(city) != "" {
				fallback = fmt.Sprintf("If the location is unavailable, use the city %q.", strings.TrimSpace(city))
			}
			add("Weather: get the phone's current location (android get_current_location), then call the weather tool with its coordinates. Give today's conditions, high and low, and rain chance, plus one practical tip (umbrella, jacket). " + fallback)
		case SectionNowPlaying:
			add("Music: if something is playing, mention it in one short line (android now_playing).")
		}
	}
	return fmt.Sprintf("Daily review. Do these with your tools, then write one %s briefing (under %d words) laid out like a Samsung Now Brief:\n%s\n%s\nIf a source is unavailable, say so in one line and continue. Use the user's preferred language.",
		style, words, strings.Join(steps, "\n"), briefLayout(ParseSections(sectionsCSV)))
}

// sectionHeadings are the card titles; the app and the home screen widget colour a card by these words.
var sectionHeadings = map[string]string{
	SectionWeather: "## ☀️ Weather", SectionCalendar: "## 📅 Today", SectionNotifications: "## 🔔 Notifications",
	SectionMemory: "## ✅ Reminders", SectionNowPlaying: "## 🎵 Now playing",
}

// briefLayout is the shape the app and the widget turn into cards. Only the chosen sections are named.
func briefLayout(sections []string) string {
	var heads []string
	for _, sec := range []string{SectionWeather, SectionCalendar, SectionNotifications, SectionMemory, SectionNowPlaying} {
		for _, w := range sections {
			if w == sec {
				heads = append(heads, fmt.Sprintf("%q", sectionHeadings[sec]))
			}
		}
	}
	return "Layout: the first line is a short greeting that starts with \"Good morning\" (or the right time of day), followed by one sentence with the single most important thing today. " +
		"Then one section per source, each starting with a heading line exactly like " + strings.Join(heads, ", ") + ", " +
		"and under it 1 to 4 short lines starting with \"- \" (times like 09:00, temperatures like 18°, no tables, no bold)."
}
