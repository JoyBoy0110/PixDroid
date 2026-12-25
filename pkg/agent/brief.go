package agent

import (
	"context"
	"errors"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/dailyreview"
	"github.com/JoyBoy0110/pixdroid/pkg/logger"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

var localeLanguages = map[string]string{"en": "English", "ja": "Japanese", "he": "Hebrew"}

// composeDailyBrief builds the daily brief as separate small requests, one per section, each using its own tool
// (calendar → android query_events, weather → android get_current_location + the weather tool, ...). The sections run
// side by side and are joined into one brief at the end. It returns ok=false when the person wrote a custom brief
// prompt, which then runs the ordinary way.
func (al *AgentLoop) composeDailyBrief(ctx context.Context, opts processOptions) (string, bool) {
	if al.cfg == nil {
		return "", false
	}
	al.cfg.RLock()
	dr := al.cfg.DailyReview
	al.cfg.RUnlock()
	if dr.Prompt != "" {
		return "", false
	}
	started := time.Now()
	in := dailyreview.ComposeInput{
		Sections: dailyreview.ParseSections(dr.Sections),
		City:     dr.City,
		Length:   dr.Length,
		Lang:     localeLanguages[opts.Locale],
		Now:      started,
		Plain:    plainSection(localeLanguages[opts.Locale]),
		Exec: func(ctx context.Context, tool string, args map[string]interface{}) (string, error) {
			res := al.tools.ExecuteWithContext(ctx, tool, args, opts.Channel, opts.ChatID, nil)
			if res == nil {
				return "", nil
			}
			if res.IsError {
				if res.Err != nil {
					return "", res.Err
				}
				return "", errors.New(res.ForLLM)
			}
			return res.ForLLM, nil
		},
		Write: func(ctx context.Context, system, user string) (string, error) {
			resp, err := al.provider.Chat(ctx, []providers.Message{
				{Role: "system", Content: system},
				{Role: "user", Content: user},
			}, nil, al.model, map[string]interface{}{"max_tokens": 400})
			if err != nil {
				return "", err
			}
			return resp.Content, nil
		},
	}
	text := dailyreview.Compose(ctx, in)
	logger.InfoCF("agent", "Daily brief composed from parts", map[string]interface{}{"sections": len(in.Sections), "ms": time.Since(started).Milliseconds()})
	return text, true
}

// plainSection writes the calendar part of the brief straight from the events: a list needs no model.
// Other languages still go to the model, which can word the headings and times in them.
func plainSection(lang string) func(string, string) (string, bool) {
	return func(section, data string) (string, bool) {
		if section != dailyreview.SectionCalendar || (lang != "" && lang != "English") {
			return "", false
		}
		events := parseEventsResult(data)
		if len(events) == 0 {
			return "", false
		}
		var timed, allDay []string
		for _, e := range events {
			if e.AllDay {
				allDay = append(allDay, "- All day: "+e.Title)
				continue
			}
			line := "- " + e.Title
			if st, err := time.Parse("2006-01-02T15:04:05", e.Start); err == nil {
				line = "- " + st.Format("15:04") + " " + e.Title
			}
			if e.Location != "" {
				line += " (" + e.Location + ")"
			}
			timed = append(timed, line)
		}
		return strings.Join(append(timed, allDay...), "\n"), true
	}
}
