// Package events turns the text of a message (an email notification, a ticket confirmation)
// into a calendar event, or says there is none. One short LLM call, no tools, no history.
package events

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"regexp"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

const maxChars = 3000

// Event is the extraction result. Start/End are local times as "2006-01-02T15:04".
type Event struct {
	IsEvent  bool   `json:"is_event"`
	Title    string `json:"title"`
	Start    string `json:"start"`
	End      string `json:"end"`
	Location string `json:"location"`
	AllDay   bool   `json:"all_day"`
	Details  string `json:"details,omitempty"`
}

// Prompt builds the instruction; now is the user's local time so relative dates resolve.
func Prompt(now time.Time) string {
	return fmt.Sprintf(
		"You extract calendar events from a message (often an email notification: ticket, booking, reservation, invitation, appointment). "+
			"Today is %s (%s). Reply with ONE JSON object and nothing else: "+
			`{"is_event":bool,"title":string,"start":"YYYY-MM-DDTHH:MM","end":"YYYY-MM-DDTHH:MM or empty","location":string,"all_day":bool}. `+
			"is_event is true only if the message confirms or invites to something with a concrete date (and time if given). "+
			"Promotions, receipts, newsletters, shipping updates and past events are not events. Use the message's language for the title, keep it short. "+
			"If only a date is given set all_day true and start to that date at 00:00.",
		now.Format("2006-01-02 15:04"), now.Weekday())
}

// Parse reads the model's reply, tolerating code fences and surrounding text.
func Parse(reply string) (Event, error) {
	i, j := strings.Index(reply, "{"), strings.LastIndex(reply, "}")
	if i < 0 || j <= i {
		return Event{}, errors.New("no JSON in the reply")
	}
	var e Event
	if err := json.Unmarshal([]byte(reply[i:j+1]), &e); err != nil {
		return Event{}, err
	}
	e.Title = strings.TrimSpace(e.Title)
	if e.IsEvent {
		if e.Title == "" {
			e.IsEvent = false
		}
		if _, err := time.Parse("2006-01-02T15:04", e.Start); err != nil {
			e.IsEvent = false
		}
	}
	return e, nil
}

var reNotEvent = regexp.MustCompile(`(?i)\d\s*%\s*off|\bsale\b|\boffer\b|\bdiscount\b|\bstatement\b|unsubscribe|מבצע|הנחה`)

// fallback is the rule reading for when no model answered. Adverts and statements carry dates too,
// and a wrong calendar entry is worse than a missed one.
func fallback(text string, now time.Time) Event {
	if reNotEvent.MatchString(text) {
		return Event{}
	}
	return Rules(text, now)
}

// Extract asks the model whether text describes an event.
func Extract(ctx context.Context, p providers.LLMProvider, model, text string, now time.Time) (Event, error) {
	text = strings.TrimSpace(text)
	if text == "" {
		return Event{}, errors.New("nothing to analyse")
	}
	if len([]rune(text)) > maxChars {
		text = string([]rune(text)[:maxChars])
	}
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	resp, err := p.Chat(ctx, []providers.Message{
		{Role: "system", Content: Prompt(now)},
		{Role: "user", Content: text},
	}, nil, model, map[string]interface{}{"temperature": 0})
	if err != nil {
		// Rate limits and outages must not cost the user the event: read the plain dates and times ourselves.
		if ev := fallback(text, now); ev.IsEvent {
			return ev, nil
		}
		return Event{}, err
	}
	ev, perr := Parse(resp.Content)
	if perr != nil {
		if r := fallback(text, now); r.IsEvent {
			return r, nil
		}
	}
	return ev, perr
}

// ExtractImage reads a picture (a ticket, a booking screenshot, a flyer, an invitation) with a vision-capable model.
// image is a data URL ("data:image/jpeg;base64,..."); note is any text the person sent with it.
func ExtractImage(ctx context.Context, p providers.LLMProvider, model, image, note string, now time.Time) (Event, error) {
	if !strings.HasPrefix(image, "data:image/") {
		return Event{}, errors.New("not an image")
	}
	ctx, cancel := context.WithTimeout(ctx, 60*time.Second)
	defer cancel()
	ask := "Read this picture and extract the calendar event it shows."
	if n := strings.TrimSpace(note); n != "" {
		ask += " The person says: " + n
	}
	resp, err := p.Chat(ctx, []providers.Message{
		{Role: "system", Content: Prompt(now) + " The message is a picture: read the text in it (any language; titles may be in Hebrew). Put seat, hall, order number and similar details in details."},
		{Role: "user", Content: ask, Media: []string{image}},
	}, nil, model, map[string]interface{}{"temperature": 0})
	if err != nil {
		return Event{}, err
	}
	return Parse(resp.Content)
}
