package agent

import (
	"context"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/debuglog"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

// isModelFailure reports whether a turn failed because no model could answer.
func isModelFailure(err error) bool {
	return err != nil && strings.Contains(err.Error(), "LLM call failed")
}

// offlineFallback runs a direct phone command without any model, for when every model has failed.
// It returns false when the message is not a command it is sure about.
func (al *AgentLoop) offlineFallback(ctx context.Context, msg bus.InboundMessage, text string) (string, bool) {
	return al.runOffline(ctx, msg, text, false)
}

// fastLane answers simple, unambiguous commands (time, maths, timers, alarms, reminders, flashlight, DND, ringer,
// opening an app) straight from the rule engine: no model round trip, so they take milliseconds.
// Anything it is not sure of, or that fails, falls through to the model.
func (al *AgentLoop) fastLane(ctx context.Context, msg bus.InboundMessage) (string, bool) {
	return al.runOffline(ctx, msg, msg.Content, true)
}

// fastKinds are the plan kinds the fast lane may run. Calls, navigation, calendar and "play X" still go to the model.
func fastAllowed(p offlinePlan) bool {
	switch p.Kind {
	case "time", "date", "math", "app":
		return true
	case "android":
		switch p.What {
		case "set_timer", "set_alarm", "set_reminder", "dismiss_alarm", "flashlight", "set_dnd", "set_ringer_mode":
			return true
		}
	}
	return false
}

func (al *AgentLoop) runOffline(ctx context.Context, msg bus.InboundMessage, text string, fast bool) (string, bool) {
	now := time.Now()
	plan, ok := parseOffline(text, now)
	if !ok || (fast && !fastAllowed(plan)) {
		return "", false
	}
	failedReply := func() (string, bool) {
		if fast {
			return "", false // let the model try
		}
		return offlineFailed(plan.He), true
	}
	if fast {
		debuglog.Default.Addf("fast", "%q handled without the model (kind=%s %s)", debuglog.Clip(text, 60), plan.Kind, plan.What)
	} else {
		debuglog.Default.Addf("offline", "no model answered, running %q without one (kind=%s)", debuglog.Clip(text, 60), plan.Kind)
	}
	switch plan.Kind {
	case "time":
		return offlineTime(now, plan.He), true
	case "date":
		return offlineDate(now, plan.He), true
	case "math":
		return offlineConfirm(plan), true
	}
	if _, has := al.tools.Get("android"); !has {
		return "", false
	}
	run := func(args map[string]interface{}) *tools.ToolResult {
		return al.tools.ExecuteWithContext(ctx, "android", args, msg.Channel, msg.ChatID, nil)
	}
	failed := func(r *tools.ToolResult) bool { return r == nil || r.IsError || r.Err != nil }
	switch plan.Kind {
	case "android":
		if r := run(plan.Args); failed(r) {
			debuglog.Default.Addf("offline", "%s failed: %s", plan.What, debuglog.Clip(resultText(r), 120))
			return failedReply()
		}
		return offlineConfirm(plan), true
	case "call":
		r := run(plan.Args)
		if failed(r) && plan.Alt != nil {
			r = run(plan.Alt)
		}
		if failed(r) {
			debuglog.Default.Addf("offline", "call failed: %s", debuglog.Clip(resultText(r), 120))
			return failedReply()
		}
		return offlineConfirm(plan), true
	case "app":
		r := run(map[string]interface{}{"action": "search_apps", "query": plan.Name})
		if failed(r) {
			return failedReply()
		}
		pkg, label, found := pickLaunchable(r.ForLLM, plan.Name)
		if !found {
			return failedReply()
		}
		if r2 := run(map[string]interface{}{"action": "launch_app", "package_name": pkg}); failed(r2) {
			return failedReply()
		}
		plan.Name = label
		return offlineConfirm(plan), true
	case "calendar":
		day := time.Date(now.Year(), now.Month(), now.Day()+plan.Day, 0, 0, 0, 0, now.Location())
		const layout = "2006-01-02T15:04:05"
		r := run(map[string]interface{}{"action": "query_events", "start_time": day.Format(layout), "end_time": day.Add(24*time.Hour - time.Second).Format(layout)})
		if failed(r) {
			return failedReply()
		}
		return offlineEvents(parseEventsResult(r.ForLLM), plan.Day, plan.He), true
	}
	return "", false
}

func resultText(r *tools.ToolResult) string {
	switch {
	case r == nil:
		return ""
	case r.Err != nil:
		return r.Err.Error()
	}
	return r.ForLLM
}
