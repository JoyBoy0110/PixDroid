package agent

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/bus"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
	"github.com/JoyBoy0110/pixdroid/pkg/tools"
)

// scriptProvider answers with the scripted replies, then fails; it remembers what it was sent.
type scriptProvider struct {
	mockProvider
	replies []*providers.LLMResponse
	seen    [][]providers.Message
}

func (p *scriptProvider) Chat(_ context.Context, m []providers.Message, _ []providers.ToolDefinition, _ string, _ map[string]interface{}) (*providers.LLMResponse, error) {
	p.seen = append(p.seen, append([]providers.Message(nil), m...))
	if len(p.seen) > len(p.replies) {
		return nil, errors.New("503 unavailable")
	}
	return p.replies[len(p.seen)-1], nil
}

// phoneStub records the actions run and fails any event titled "bad".
type phoneStub struct {
	calendarStub
	ran *[]string
}

func (s phoneStub) Execute(_ context.Context, args map[string]interface{}) *tools.ToolResult {
	*s.ran = append(*s.ran, fmt.Sprint(args["action"]))
	if args["title"] == "bad" {
		return tools.ErrorResult("Failed to create event: nope")
	}
	return &tools.ToolResult{ForLLM: "Event created: x (ID: 1)"}
}

func stepsReply(last bool, titles ...string) *providers.LLMResponse {
	var steps []interface{}
	for _, title := range titles {
		action := "create_event"
		if title == "-" {
			action = "delete_event"
		}
		steps = append(steps, map[string]interface{}{"action": action, "title": title, "start_time": "2026-12-28T09:15:00"})
	}
	return &providers.LLMResponse{ToolCalls: []providers.ToolCall{{ID: "s" + titles[0], Name: "android",
		Arguments: map[string]interface{}{"action": "steps", "steps": steps, "last": last}}}}
}

func runSteps(t *testing.T, maxRounds int, replies ...*providers.LLMResponse) (string, *scriptProvider, []string, *AgentLoop) {
	t.Helper()
	cfg := testConfig(t)
	if maxRounds > 0 {
		cfg.Agents.Defaults.MaxToolIterations = maxRounds
	}
	p := &scriptProvider{replies: replies}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), p)
	var ran []string
	al.RegisterTool(phoneStub{ran: &ran})
	got, err := al.ProcessDirect(context.Background(), "do it", "k")
	if err != nil {
		t.Fatal(err)
	}
	return got, p, ran, al
}

func TestStepsRunWithOneModelCall(t *testing.T) {
	got, p, ran, _ := runSteps(t, 0, stepsReply(true, "a", "b", "c", "d", "e", "-"))
	if len(p.seen) != 1 || strings.Join(ran, ",") != "create_event,create_event,create_event,create_event,create_event,delete_event" {
		t.Fatalf("calls=%d ran=%v", len(p.seen), ran)
	}
	if !strings.HasPrefix(got, "Done: 6 of 6.") || !strings.Contains(got, "and 1 more") {
		t.Fatalf("reply = %q", got)
	}
}

func TestFailedStepStopsLaterDeletes(t *testing.T) {
	got, p, ran, _ := runSteps(t, 0, stepsReply(true, "bad", "-", "b"), &providers.LLMResponse{Content: "One failed."})
	if len(p.seen) != 2 || got != "One failed." || strings.Join(ran, ",") != "create_event,create_event" {
		t.Fatalf("calls=%d reply=%q ran=%v", len(p.seen), got, ran)
	}
}

func TestModelFailureMidTaskReportsFromLedger(t *testing.T) {
	got, p, _, al := runSteps(t, 0, stepsReply(false, "bad", "a", "-"), stepsReply(false, "b"))
	for _, want := range []string{"2 of 4 steps done.", "Not done: create event bad", "delete event -", "No model was free"} {
		if !strings.Contains(got, want) {
			t.Errorf("reply %q lacks %q", got, want)
		}
	}
	last := p.seen[1][len(p.seen[1])-1]
	if last.Role != "tool" || !strings.Contains(last.Content, "[Progress this turn: done: create event a") {
		t.Errorf("progress note missing: %q", last.Content)
	}
	for _, m := range al.sessions.GetHistory("k") {
		if strings.Contains(m.Content, "[Progress") {
			t.Errorf("progress note was saved: %q", m.Content)
		}
	}
}

func TestOutOfRoundsReportsFromLedger(t *testing.T) {
	got, _, _, _ := runSteps(t, 1, stepsReply(false, "bad", "a"))
	if !strings.HasPrefix(got, "1 of 2 steps done.") || !strings.Contains(got, "I stopped after 1 rounds") {
		t.Fatalf("reply = %q", got)
	}
}

func TestSwitchedOffCategoryIsRefusedInsideSteps(t *testing.T) {
	cfg := testConfig(t)
	cfg.Tools.Android.Enabled, cfg.Tools.Android.Calendar.Enabled = true, false
	p := &scriptProvider{replies: []*providers.LLMResponse{stepsReply(true, "a"), {Content: "Off."}}}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), p)
	if _, err := al.ProcessDirectWithChannel(context.Background(), "do it", "k", "websocket", "c"); err != nil {
		t.Fatal(err)
	}
	if len(p.seen) != 2 || !strings.Contains(p.seen[1][len(p.seen[1])-1].Content, "unknown action: create_event") {
		t.Fatalf("calls=%d last=%q", len(p.seen), p.seen[len(p.seen)-1][len(p.seen[len(p.seen)-1])-1].Content)
	}
}

// Steps not marked last must go back to the model even when each one has an instant reply.
func TestUnfinishedStepsDoNotEndTheTurn(t *testing.T) {
	got, p, _, _ := runSteps(t, 0, stepsReply(false, "a", "b"), &providers.LLMResponse{Content: "All of it is done."})
	if len(p.seen) != 2 || got != "All of it is done." {
		t.Fatalf("calls=%d reply=%q", len(p.seen), got)
	}
}

// The logged incident: 16 creates, 2 more, then 14 updates. A step list is one tool call, so the
// default limit of 30 a minute refuses nothing and the history stays short.
func TestStepListCountsAsOneToolCall(t *testing.T) {
	list := func(action string, n int, last bool) *providers.LLMResponse {
		var steps []interface{}
		for i := 0; i < n; i++ {
			steps = append(steps, map[string]interface{}{"action": action, "event_id": fmt.Sprint(i),
				"title": fmt.Sprintf("m%d-%d", n, i), "start_time": "2026-12-28T09:15:00"})
		}
		return &providers.LLMResponse{ToolCalls: []providers.ToolCall{{ID: fmt.Sprintf("c%d", n), Name: "android",
			Arguments: map[string]interface{}{"action": "steps", "steps": steps, "last": last}}}}
	}
	got, p, ran, al := runSteps(t, 0, list("create_event", 16, false), list("create_event", 2, false), list("update_event", 14, true))
	if len(p.seen) != 3 || len(ran) != 32 || strings.Contains(got, "Rate limited") {
		t.Fatalf("calls=%d ran=%d reply=%q", len(p.seen), len(ran), got)
	}
	third := p.seen[2]
	if len(third) != 6 || third[3].ToolCallID != "c16" || !strings.HasPrefix(third[3].Content, "1. Event created") ||
		!strings.Contains(third[3].Content, "\n16. Event created") {
		t.Fatalf("messages=%d first result=%q", len(third), third[3].Content)
	}
	saved := 0
	for _, m := range al.sessions.GetHistory("k") {
		if m.Role == "tool" {
			saved++
		}
	}
	if saved != 3 {
		t.Fatalf("saved tool messages = %d, want one per model call", saved)
	}
}

func TestRateLimitStillRefusesRealCalls(t *testing.T) {
	cfg := testConfig(t)
	cfg.RateLimits.MaxToolCallsPerMinute = 1
	first, second := stepsReply(true, "a", "b"), stepsReply(true, "c", "d")
	p := &scriptProvider{replies: []*providers.LLMResponse{
		{ToolCalls: append(first.ToolCalls, second.ToolCalls...)}, {Content: "Half."}}}
	al := NewAgentLoop(cfg, bus.NewMessageBus(), p)
	var ran []string
	al.RegisterTool(phoneStub{ran: &ran})
	if _, err := al.ProcessDirect(context.Background(), "do it", "k"); err != nil {
		t.Fatal(err)
	}
	refused := p.seen[1][len(p.seen[1])-1]
	if len(ran) != 2 || refused.ToolCallID != "sc" || !strings.Contains(refused.Content, "2. Rate limited") {
		t.Fatalf("ran=%v result=%q", ran, refused.Content)
	}
}

// cancelStub cancels the turn while running the step titled "stop".
type cancelStub struct {
	calendarStub
	cancel context.CancelFunc
}

func (s cancelStub) Execute(ctx context.Context, args map[string]interface{}) *tools.ToolResult {
	if args["title"] == "stop" {
		s.cancel()
	}
	return s.calendarStub.Execute(ctx, args)
}

func TestCancelMidListKeepsWhatRan(t *testing.T) {
	al := NewAgentLoop(testConfig(t), bus.NewMessageBus(), &scriptProvider{replies: []*providers.LLMResponse{stepsReply(true, "a", "stop", "c")}})
	ctx, cancel := context.WithCancel(context.Background())
	al.RegisterTool(cancelStub{cancel: cancel})
	if _, err := al.ProcessDirect(ctx, "do it", "k"); err != nil {
		t.Fatal(err)
	}
	for _, m := range al.sessions.GetHistory("k") {
		if m.Role == "tool" && strings.Contains(m.Content, "2. Event created") && strings.Contains(m.Content, "3. Not run") {
			return
		}
	}
	t.Fatalf("results not saved: %+v", al.sessions.GetHistory("k"))
}

func TestAsksWeeklyRepeat(t *testing.T) {
	for text, want := range map[string]bool{
		"set every Monday and Wednesday until the 18.2.2027 a meeting": true,
		"a class each friday": true,
		"תקבע כל יום שני ורביעי פגישה": true,
		"בכל שלישי":                        true,
		"every day until Monday":           false,
		"כל יום עד שני":                    false,
		"כל שני ימים":                      false,
		"a meeting on Monday":              false,
		"every Monday to Wednesday":        false,
		"lunch with every one next monday": false,
	} {
		if got := asksWeeklyRepeat(text); got != want {
			t.Errorf("%q: got %v", text, got)
		}
	}
}

// Listed Sunday and Tuesday dates are refused with nothing run; the corrected call then runs.
func TestWrongWeekdaysAreRefusedBeforeRunning(t *testing.T) {
	var steps []interface{}
	for _, d := range []string{"2026-12-28", "2026-12-29", "2027-01-03"} {
		steps = append(steps, map[string]interface{}{"action": "create_event", "title": "not a daily", "start_time": d + "T09:15:00"})
	}
	call := func(args map[string]interface{}) *providers.LLMResponse {
		return &providers.LLMResponse{ToolCalls: []providers.ToolCall{{ID: "c", Name: "android", Arguments: args}}}
	}
	p := &scriptProvider{replies: []*providers.LLMResponse{
		call(map[string]interface{}{"action": "steps", "steps": steps, "last": true}),
		call(map[string]interface{}{"action": "create_event", "title": "not a daily", "start_time": "2026-12-28T09:15:00",
			"end_time": "2026-12-28T10:00:00", "repeat_days": "MO,WE", "repeat_until": "2027-01-06"}),
		{Content: "Added."},
	}}
	al := NewAgentLoop(testConfig(t), bus.NewMessageBus(), p)
	var ran []string
	al.RegisterTool(phoneStub{ran: &ran})
	if _, err := al.ProcessDirect(context.Background(), `every Monday and Wednesday until 6.1.2027 a meeting "not a daily"`, "k"); err != nil {
		t.Fatal(err)
	}
	refusal := p.seen[1][len(p.seen[1])-1].Content
	for _, want := range []string{"2026-12-29 is a Tuesday, 2027-01-03 is a Sunday", "asked for Monday and Wednesday", "Nothing from this call was added"} {
		if !strings.Contains(refusal, want) {
			t.Errorf("refusal %q lacks %q", refusal, want)
		}
	}
	if len(ran) != 4 { // 28 Dec, 30 Dec, 4 Jan, 6 Jan
		t.Fatalf("ran %v", ran)
	}
}

// A one-off event next to a weekly repeat is not part of the repeat.
func TestOneOffNextToARepeatIsKept(t *testing.T) {
	one := func(title, start string) providers.ToolCall {
		return providers.ToolCall{Name: "android", Arguments: map[string]interface{}{"action": "create_event", "title": title, "start_time": start + "T09:00:00"}}
	}
	calls := []providers.ToolCall{one("gym", "2026-12-28"), one("gym", "2027-01-04"), one("lunch", "2026-12-26")}
	if got := offDayRefusals("every Monday gym until 5.1, and lunch tomorrow", calls, []int{0, 0, 0}); len(got) != 0 {
		t.Fatalf("refused: %v", got)
	}
}

func TestFinalReplyCoversTheWholeTurn(t *testing.T) {
	got, _, _, _ := runSteps(t, 0, stepsReply(false, "a", "b"), stepsReply(true, "c"))
	if !strings.HasPrefix(got, "Done: 3 of 3.") || !strings.Contains(got, "create event a ") {
		t.Errorf("two rounds: %q", got)
	}
	got, _, _, _ = runSteps(t, 0, stepsReply(false, "bad"), stepsReply(true, "c"))
	if !strings.HasPrefix(got, "1 of 2 steps done. Not done: create event bad") {
		t.Errorf("earlier failure: %q", got)
	}
}

func TestRepeatIsReportedAsOneLine(t *testing.T) {
	p := &scriptProvider{replies: []*providers.LLMResponse{{ToolCalls: []providers.ToolCall{{ID: "c", Name: "android",
		Arguments: map[string]interface{}{"action": "create_event", "title": "not a daily", "start_time": "2026-12-28T09:15:00",
			"end_time": "2026-12-28T10:00:00", "repeat_days": "MO,WE", "repeat_until": "2027-02-18"}}}}}}
	al := NewAgentLoop(testConfig(t), bus.NewMessageBus(), p)
	var ran []string
	al.RegisterTool(phoneStub{ran: &ran})
	got, err := al.ProcessDirect(context.Background(), "every Monday and Wednesday until 18.2.2027", "k")
	if err != nil || len(p.seen) != 1 || len(ran) != 16 || got != "Added 16 events: not a daily, Mon 28 Dec 09:15 to Wed 17 Feb 09:15." {
		t.Fatalf("calls=%d ran=%d reply=%q err=%v", len(p.seen), len(ran), got, err)
	}
}

// eventStub answers a lookup with one event and reports deletions.
type eventStub struct{ calendarStub }

func (s eventStub) Execute(ctx context.Context, args map[string]interface{}) *tools.ToolResult {
	if args["action"] == "query_events" {
		return &tools.ToolResult{ForLLM: "Events found: 1\n---\nID: 7\nTitle: not a daily\nStart: 2026-12-28T09:15:00\nEnd: 2026-12-28T10:00:00"}
	}
	return s.calendarStub.Execute(ctx, args)
}

func TestDeleteRequestDoesNotEndWithTheEventList(t *testing.T) {
	ask := func(text string, replies ...*providers.LLMResponse) (string, int) {
		p := &scriptProvider{replies: replies}
		al := NewAgentLoop(testConfig(t), bus.NewMessageBus(), p)
		al.RegisterTool(eventStub{})
		got, err := al.ProcessDirectWithChannel(context.Background(), text, "k", "websocket", "c")
		if err != nil {
			t.Fatal(err)
		}
		return got, len(p.seen)
	}
	query := &providers.LLMResponse{ToolCalls: []providers.ToolCall{{ID: "q", Name: "android",
		Arguments: map[string]interface{}{"action": "query_events", "start_time": "2026-12-28T00:00:00", "end_time": "2027-02-19T00:00:00"}}}}

	got, calls := ask(`delete all the "not a daily" entries in my calender`, query, stepsReply(true, "-"))
	if calls != 2 || strings.Contains(got, "<pixcal>") || !strings.HasPrefix(got, "Done: 1 of 1.") {
		t.Errorf("delete: calls=%d reply=%q", calls, got)
	}
	got, calls = ask("what do I have next week", query)
	if calls != 1 || !strings.HasPrefix(got, "You have 1 event:") || !strings.Contains(got, "not a daily") {
		t.Errorf("lookup: calls=%d reply=%q", calls, got)
	}
}
