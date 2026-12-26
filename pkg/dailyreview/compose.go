package dailyreview

import (
	"context"
	"fmt"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/debuglog"
)

// Exec runs one tool and returns its text. Write asks the model for text (no tools).
type (
	Exec  func(ctx context.Context, tool string, args map[string]interface{}) (string, error)
	Write func(ctx context.Context, system, user string) (string, error)
)

// ComposeInput is everything the brief needs. Each section is its own small job: its tool is run directly,
// then one short model request turns that data into a few lines. The parts run side by side and are joined at the end.
type ComposeInput struct {
	Sections []string
	City     string
	Length   string
	Lang     string // e.g. "English"; empty means the language of the data
	Now      time.Time
	Exec     Exec
	Write    Write
	// Plain writes a section from its data without the model; false means the model should.
	Plain func(section, data string) (string, bool)
	// PartTimeout bounds one section (default 40 s).
	PartTimeout time.Duration
}

// DisplayOrder is the order the sections are shown in.
var DisplayOrder = []string{SectionWeather, SectionCalendar, SectionNotifications, SectionMemory, SectionNowPlaying}

// Heading is the card title of a section.
func Heading(sec string) string { return sectionHeadings[sec] }

var reLat = regexp.MustCompile(`Latitude:\s*(-?[\d.]+)`)
var reLon = regexp.MustCompile(`Longitude:\s*(-?[\d.]+)`)

// parseLatLon reads the android get_current_location answer.
func parseLatLon(s string) (float64, float64, bool) {
	a, b := reLat.FindStringSubmatch(s), reLon.FindStringSubmatch(s)
	if a == nil || b == nil {
		return 0, 0, false
	}
	lat, err1 := strconv.ParseFloat(a[1], 64)
	lon, err2 := strconv.ParseFloat(b[1], 64)
	return lat, lon, err1 == nil && err2 == nil
}

type partJob struct {
	title string // what the section is, for the model
	ask   string // what to write from the data
	empty string // the line to show when the data says there is nothing (no model needed)
	fetch func(ctx context.Context, in ComposeInput) (string, error)
}

func lines(length string) string {
	switch strings.ToLower(strings.TrimSpace(length)) {
	case "short":
		return "1 or 2"
	case "detailed":
		return "3 to 5"
	}
	return "2 to 3"
}

func jobFor(sec string) (partJob, bool) {
	switch sec {
	case SectionCalendar:
		return partJob{
			title: "Today's calendar",
			ask:   "List today's events in time order with their times; mention a conflict or a long gap if there is one. All-day events go last.",
			empty: "- Nothing planned today.",
			fetch: func(ctx context.Context, in ComposeInput) (string, error) {
				day := time.Date(in.Now.Year(), in.Now.Month(), in.Now.Day(), 0, 0, 0, 0, in.Now.Location())
				return in.Exec(ctx, "android", map[string]interface{}{
					"action": "query_events", "start_time": day.Format("2006-01-02T15:04:05"), "end_time": day.AddDate(0, 0, 1).Format("2006-01-02T15:04:05"),
				})
			},
		}, true
	case SectionNotifications:
		return partJob{
			title: "Notifications from the last 12 hours",
			ask:   "Mention only what matters, grouped by app. Skip ads, music players and chatter.",
			empty: "- No new notifications.",
			fetch: func(ctx context.Context, in ComposeInput) (string, error) {
				return in.Exec(ctx, "android", map[string]interface{}{"action": "read_notifications", "since_minutes": 720, "brief": true})
			},
		}, true
	case SectionMemory:
		return partJob{
			title: "Reminders",
			ask:   "List what is due or relevant today.",
			empty: "- No reminders for today.",
			fetch: func(ctx context.Context, in ComposeInput) (string, error) {
				rem, err := in.Exec(ctx, "android", map[string]interface{}{"action": "list_reminders"})
				mem, _ := in.Exec(ctx, "memory", map[string]interface{}{"action": "read_long_term"})
				if strings.Contains(strings.ToLower(mem), "no long-term memory") {
					mem = ""
				}
				if err != nil && mem == "" {
					return "", err
				}
				return strings.TrimSpace(rem + "\n" + mem), nil
			},
		}, true
	case SectionNowPlaying:
		return partJob{
			title: "Music",
			ask:   "One short line about what is playing.",
			empty: "- Nothing is playing.",
			fetch: func(ctx context.Context, in ComposeInput) (string, error) {
				return in.Exec(ctx, "android", map[string]interface{}{"action": "now_playing"})
			},
		}, true
	case SectionWeather:
		return partJob{
			title: "Weather",
			ask:   "Today's conditions, the high and low and the rain chance, plus one practical tip (umbrella, jacket).",
			fetch: func(ctx context.Context, in ComposeInput) (string, error) {
				loc, err := in.Exec(ctx, "android", map[string]interface{}{"action": "get_current_location"})
				if lat, lon, ok := parseLatLon(loc); err == nil && ok {
					return in.Exec(ctx, "weather", map[string]interface{}{"latitude": lat, "longitude": lon})
				}
				if c := strings.TrimSpace(in.City); c != "" {
					return in.Exec(ctx, "weather", map[string]interface{}{"city": c})
				}
				return "", fmt.Errorf("the phone's location is not available")
			},
		}, true
	}
	return partJob{}, false
}

var reNothing = regexp.MustCompile(`(?i)^\s*(no |0 )(events?|notifications?|reminders?)|^\s*events found: 0\b|nothing (is )?(playing|found)|no (media|music)|not playing`)

func isNothing(data string) bool {
	d := strings.TrimSpace(data)
	return d == "" || reNothing.MatchString(d)
}

// Compose builds the whole brief: one request per section in parallel, then a greeting, then the parts joined in order.
func Compose(ctx context.Context, in ComposeInput) string {
	if in.PartTimeout <= 0 {
		in.PartTimeout = 40 * time.Second
	}
	want := map[string]bool{}
	for _, s := range in.Sections {
		want[s] = true
	}
	texts := map[string]string{}
	var mu sync.Mutex
	var wg sync.WaitGroup
	for _, sec := range DisplayOrder {
		if !want[sec] {
			continue
		}
		job, ok := jobFor(sec)
		if !ok {
			continue
		}
		wg.Add(1)
		go func(sec string, job partJob) {
			defer wg.Done()
			pctx, cancel := context.WithTimeout(ctx, in.PartTimeout)
			defer cancel()
			text := runPart(pctx, in, sec, job)
			mu.Lock()
			texts[sec] = text
			mu.Unlock()
		}(sec, job)
	}
	wg.Wait()
	var sections []string
	for _, sec := range DisplayOrder {
		if t, ok := texts[sec]; ok {
			sections = append(sections, Heading(sec)+"\n"+t)
		}
	}
	return greeting(ctx, in, texts) + "\n\n" + strings.Join(sections, "\n\n")
}

func (in ComposeInput) systemPrompt(extra string) string {
	lang := "the language of the data"
	if strings.TrimSpace(in.Lang) != "" {
		lang = in.Lang
	}
	return "You write a piece of a phone's daily brief. Use only the data you are given, never invent anything. Write in " + lang + ". " + extra
}

func runPart(ctx context.Context, in ComposeInput, sec string, job partJob) string {
	data, err := job.fetch(ctx, in)
	if err != nil || (sec != SectionWeather && isNothing(data)) {
		if err != nil {
			return "- " + strings.TrimSuffix(job.title, ".") + " is not available right now."
		}
		return job.empty
	}
	if isNothing(data) {
		return "- " + job.title + " is not available right now."
	}
	if in.Plain != nil {
		if out, ok := in.Plain(sec, data); ok {
			return out
		}
	}
	sys := in.systemPrompt(fmt.Sprintf("Output only %s short lines, each starting with \"- \". Times like 09:00, temperatures like 18°. No headings, no bold, no tables.", lines(in.Length)))
	user := fmt.Sprintf("Section: %s.\nNow: %s.\n%s\n\nData:\n%s", job.title, in.Now.Format("Mon 2 Jan 15:04"), job.ask, data)
	out, err := in.Write(ctx, sys, user)
	out = strings.TrimSpace(out)
	if err != nil || out == "" {
		debuglog.Default.Addf("brief", "%s summary failed: %v", sec, err)
		if sec == SectionNotifications {
			if counts := appCounts(data); counts != "" {
				return counts
			}
		}
		return "- " + job.title + ": could not be summarised right now."
	}
	return out
}

func greetingWord(h int) string {
	switch {
	case h < 5:
		return "Good night"
	case h < 12:
		return "Good morning"
	case h < 18:
		return "Good afternoon"
	}
	return "Good evening"
}

// greeting is one line that starts with the right time of day, then the one thing that matters most.
func greeting(ctx context.Context, in ComposeInput, texts map[string]string) string {
	base := greetingWord(in.Now.Hour()) + "."
	var all []string
	for _, sec := range DisplayOrder {
		if t, ok := texts[sec]; ok {
			all = append(all, Heading(sec)+"\n"+t)
		}
	}
	if len(all) == 0 {
		return base
	}
	gctx, cancel := context.WithTimeout(ctx, 20*time.Second)
	defer cancel()
	out, err := in.Write(gctx, in.systemPrompt("Output one line only: a greeting that starts with \""+greetingWord(in.Now.Hour())+"\", then one short sentence with the single most important thing today. No lists."),
		"Now: "+in.Now.Format("Mon 2 Jan 15:04")+".\n\n"+strings.Join(all, "\n\n"))
	out = strings.TrimSpace(strings.SplitN(strings.TrimSpace(out), "\n", 2)[0])
	if err != nil || out == "" {
		return base
	}
	return out
}

// appCounts is the notification section without a model: how many each app sent, from the phone's grouped list.
func appCounts(data string) string {
	var apps []string
	counts := map[string]int{}
	app := ""
	for _, line := range strings.Split(data, "\n") {
		switch {
		case strings.HasPrefix(line, "- [") && app != "":
			counts[app]++
		case !strings.HasPrefix(line, "-") && strings.HasSuffix(line, ":"):
			app = strings.TrimSuffix(line, ":")
			apps = append(apps, app)
		}
	}
	var out []string
	for _, a := range apps {
		if counts[a] > 0 {
			out = append(out, fmt.Sprintf("- %s: %d", a, counts[a]))
		}
	}
	return strings.Join(out, "\n")
}
