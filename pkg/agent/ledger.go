package agent

import (
	"fmt"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/i18n"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// stepLedger is what a turn actually changed (or failed to), so a report never depends on a model.
type stepLedger []ledgerStep

type ledgerStep struct {
	label, reason string
	ok            bool
	round         int
	event         string // title, for a created event
	start         time.Time
	allDay        bool
}

const (
	maxListedSteps   = 5
	maxProgressRunes = 600
)

func (l *stepLedger) add(round int, tool string, args map[string]interface{}, result string, ok bool) {
	label := stepLabel(tool, args)
	reason, _, _ := strings.Cut(strings.TrimSpace(result), "\n")
	if ok {
		// A retry that worked replaces the earlier failure of the same step.
		for i := len(*l) - 1; i >= 0; i-- {
			if old := (*l)[i]; !old.ok && old.label == label && old.round < round {
				*l = append((*l)[:i], (*l)[i+1:]...)
			}
		}
	}
	step := ledgerStep{label: label, reason: clipRunes(reason, 80), ok: ok, round: round}
	if tool == "android" && args["action"] == "create_event" {
		step.event, _ = args["title"].(string)
		step.start, _ = parseEventArg(args["start_time"])
		step.allDay, _ = args["all_day"].(bool)
	}
	*l = append(*l, step)
}

// stepLabel names a change in a few words: the action plus its title or main id.
func stepLabel(tool string, args map[string]interface{}) string {
	label, _ := args["action"].(string)
	if tool != "android" {
		label = strings.TrimSpace(tool + " " + label)
	}
	label = strings.ReplaceAll(label, "_", " ")
	for _, key := range []string{"title", "text", "subject", "event_id", "id", "event_ids", "match", "contact_name", "name", "package_name", "path", "to"} {
		if v := args[key]; v != nil && v != "" {
			label += " " + clipRunes(fmt.Sprint(v), 40)
			break
		}
	}
	if start, ok := parseEventArg(args["start_time"]); ok {
		label += " on " + start.Format("Mon 2 Jan 15:04")
	}
	return label
}

// listSteps joins the first few items.
func listSteps(locale string, items []string) string {
	if extra := len(items) - maxListedSteps; extra > 0 {
		items = append(append([]string(nil), items[:maxListedSteps]...), i18n.Tf(locale, "agent.steps_more", extra))
	}
	return strings.Join(items, "; ")
}

// split returns the labels that worked and, with their reasons, those that did not.
func (l stepLedger) split() (done, failed []string) {
	for _, s := range l {
		if s.ok {
			done = append(done, s.label)
		} else {
			failed = append(failed, s.label+" ("+s.reason+")")
		}
	}
	return done, failed
}

// needsReport is false for a single change that worked: its own result already says it all.
func (l stepLedger) needsReport() bool {
	_, failed := l.split()
	return len(l) > 1 || len(failed) > 0
}

// summary is the reply when the model said nothing is left to do: it covers every round of the turn.
func (l stepLedger) summary(locale string) string {
	done, failed := l.split()
	if len(failed) > 0 {
		return strings.TrimSpace(l.report(locale, ""))
	}
	if line, ok := l.series(locale); ok {
		return line
	}
	return i18n.Tf(locale, "agent.steps_done", len(done), len(l)) + " " + listSteps(locale, done)
}

// series is one line for more than 3 events with the same title, when every change worked.
func (l stepLedger) series(locale string) (string, bool) {
	if len(l) <= 3 {
		return "", false
	}
	first, last := l[0], l[0]
	for _, s := range l {
		if !s.ok || s.event == "" || s.event != l[0].event || s.start.IsZero() {
			return "", false
		}
		if s.start.Before(first.start) {
			first = s
		}
		if s.start.After(last.start) {
			last = s
		}
	}
	when := func(s ledgerStep) string {
		if s.allDay {
			return s.start.Format("Mon 2 Jan")
		}
		return s.start.Format("Mon 2 Jan 15:04")
	}
	return i18n.Tf(locale, "agent.series_added", len(l), l[0].event, when(first), when(last)), true
}

// report is the reply for a task that stopped before the model could finish it. why says what stopped it.
func (l stepLedger) report(locale, why string) string {
	done, failed := l.split()
	out := i18n.Tf(locale, "agent.steps_partial", len(done), len(l))
	if len(failed) > 0 {
		out += " " + i18n.Tf(locale, "agent.steps_not_done", listSteps(locale, failed))
	}
	return out + " " + why
}

// withProgress returns a copy of messages whose last tool result also says what is already done, so
// that a different model can carry on. The note is added to a tool result, not as a message of its own,
// to keep every provider's role order valid. messages itself is not changed.
func (l stepLedger) withProgress(messages []providers.Message) []providers.Message {
	if len(l) < 2 {
		return messages
	}
	for i := len(messages) - 1; i >= 0; i-- {
		if messages[i].Role != "tool" {
			continue
		}
		done, failed := l.split()
		state := "done: " + strings.Join(done, ", ")
		if len(failed) > 0 {
			state = clipRunes(state, maxProgressRunes/2) + "; failed: " + strings.Join(failed, ", ")
		}
		out := append([]providers.Message(nil), messages...)
		out[i].Content += "\n[Progress this turn: " + clipRunes(state, maxProgressRunes-150) +
			". Continue with what is left of the request, all in one action=steps call. Do not repeat what is done.]"
		return out
	}
	return messages
}
