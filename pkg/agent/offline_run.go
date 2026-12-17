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
	now := time.Now()
	plan, ok := parseOffline(text, now)
	if !ok {
		return "", false
	}
	debuglog.Default.Addf("offline", "no model answered, running %q without one (kind=%s)", debuglog.Clip(text, 60), plan.Kind)
	switch plan.Kind {
	case "time":
		return offlineTime(now, plan.He), true
	case "date":
		return offlineDate(now, plan.He), true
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
			return offlineFailed(plan.He), true
		}
		return offlineConfirm(plan), true
	case "call":
		r := run(plan.Args)
		if failed(r) && plan.Alt != nil {
			r = run(plan.Alt)
		}
		if failed(r) {
			debuglog.Default.Addf("offline", "call failed: %s", debuglog.Clip(resultText(r), 120))
			return offlineFailed(plan.He), true
		}
		return offlineConfirm(plan), true
	case "app":
		r := run(map[string]interface{}{"action": "search_apps", "query": plan.Name})
		if failed(r) {
			return offlineFailed(plan.He), true
		}
		pkg, label, found := pickLaunchable(r.ForLLM, plan.Name)
		if !found {
			return offlineFailed(plan.He), true
		}
		if r2 := run(map[string]interface{}{"action": "launch_app", "package_name": pkg}); failed(r2) {
			return offlineFailed(plan.He), true
		}
		plan.Name = label
		return offlineConfirm(plan), true
	case "calendar":
		day := time.Date(now.Year(), now.Month(), now.Day()+plan.Day, 0, 0, 0, 0, now.Location())
		const layout = "2006-01-02T15:04:05"
		r := run(map[string]interface{}{"action": "query_events", "start_time": day.Format(layout), "end_time": day.Add(24*time.Hour - time.Second).Format(layout)})
		if failed(r) {
			return offlineFailed(plan.He), true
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
