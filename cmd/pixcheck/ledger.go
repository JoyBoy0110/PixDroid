package main

import (
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"os"
	"strings"
)

// Entry is one fixed bug: what went wrong, why, and how to prove it stays fixed.
type Entry struct {
	ID       string    `json:"id"`
	Version  string    `json:"version"`
	Type     string    `json:"type"` // fix | feature
	Title    string    `json:"title"`
	Cause    string    `json:"cause"`
	Expect   string    `json:"expect"`
	GoTest   string    `json:"go_test,omitempty"`  // unit test that guards the cause
	SelfTest string    `json:"selftest,omitempty"` // in-app Self-test check that covers it (phone only)
	Scenario *Scenario `json:"scenario,omitempty"` // replayed against the backend
}

// Scenario sends one chat message to the backend and checks what happened.
type Scenario struct {
	Send   string            `json:"send"`
	Mode   string            `json:"mode,omitempty"`  // input mode: text (default), assistant (overlay) or voice
	Live   bool              `json:"live,omitempty"`  // needs a real model
	Mock   *MockStep         `json:"mock,omitempty"`  // what the offline mock model does
	Phone  map[string]string `json:"phone,omitempty"` // canned device-tool replies by action
	Expect Expect            `json:"expect"`
}

// MockStep scripts the offline model: optionally call tools first, then answer.
type MockStep struct {
	ToolCalls []MockCall `json:"tool_calls,omitempty"`
	Final     string     `json:"final,omitempty"`
	Fail      int        `json:"fail,omitempty"`       // answer model calls with this HTTP status (429 = out of tokens)
	FailAfter int        `json:"fail_after,omitempty"` // ...but only from the call after this many good ones
}

type MockCall struct {
	Name string                 `json:"name"`
	Args map[string]interface{} `json:"args"`
}

type Expect struct {
	ReplyContains    []string `json:"reply_contains,omitempty"`
	ReplyNotContains []string `json:"reply_not_contains,omitempty"`
	ToolsInclude     []string `json:"tools_include,omitempty"` // device actions the phone must have been asked for
	ToolsExclude     []string `json:"tools_exclude,omitempty"`
	NoLLM            bool     `json:"no_llm_call,omitempty"` // answered by the app itself, zero tokens
	MaxSeconds       int      `json:"max_seconds,omitempty"`
}

func loadLedger(path string) ([]Entry, error) {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	var entries []Entry
	if err := json.Unmarshal(data, &entries); err != nil {
		return nil, fmt.Errorf("%s: %w", path, err)
	}
	return entries, nil
}

func saveLedger(path string, entries []Entry) error {
	data, err := json.MarshalIndent(entries, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(path, append(data, '\n'), 0o644)
}

func splitList(s string) []string {
	var out []string
	for _, p := range strings.Split(s, ",") {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

func cmdList(args []string) error {
	fs := flag.NewFlagSet("list", flag.ExitOnError)
	path := fs.String("ledger", "tests/regressions.json", "ledger file")
	_ = fs.Parse(args)
	entries, err := loadLedger(*path)
	if err != nil {
		return err
	}
	for _, e := range entries {
		fmt.Printf("%-8s %-28s %s\n", e.Version, e.ID, e.Title)
	}
	return nil
}

func cmdAdd(args []string) error {
	fs := flag.NewFlagSet("add", flag.ExitOnError)
	path := fs.String("ledger", "tests/regressions.json", "ledger file")
	var e Entry
	fs.StringVar(&e.ID, "id", "", "short unique id")
	fs.StringVar(&e.Version, "version", "", "version that fixed it")
	fs.StringVar(&e.Type, "type", "fix", "fix or feature")
	fs.StringVar(&e.Title, "title", "", "one line")
	fs.StringVar(&e.Cause, "cause", "", "root cause")
	fs.StringVar(&e.Expect, "expect", "", "expected result")
	fs.StringVar(&e.GoTest, "go-test", "", "Go test guarding the cause")
	fs.StringVar(&e.SelfTest, "selftest", "", "in-app Self-test check covering it")
	send := fs.String("send", "", "scenario: message to send")
	contains := fs.String("reply-contains", "", "scenario: comma list the reply must contain")
	notContains := fs.String("reply-not-contains", "", "scenario: comma list the reply must not contain")
	inc := fs.String("tools-include", "", "scenario: device actions that must be requested")
	exc := fs.String("tools-exclude", "", "scenario: device actions that must not be requested")
	noLLM := fs.Bool("no-llm", false, "scenario: must be answered without a model call")
	live := fs.Bool("live", false, "scenario needs a real model")
	_ = fs.Parse(args)
	if e.ID == "" || e.Version == "" || e.Title == "" || e.Cause == "" || e.Expect == "" {
		return errors.New("--id, --version, --title, --cause and --expect are required")
	}
	if *send != "" {
		e.Scenario = &Scenario{Send: *send, Live: *live, Expect: Expect{
			ReplyContains: splitList(*contains), ReplyNotContains: splitList(*notContains),
			ToolsInclude: splitList(*inc), ToolsExclude: splitList(*exc), NoLLM: *noLLM,
		}}
	}
	entries, err := loadLedger(*path)
	if err != nil && !os.IsNotExist(err) {
		return err
	}
	for i := range entries {
		if entries[i].ID == e.ID {
			entries[i] = e
			fmt.Println("updated", e.ID)
			return saveLedger(*path, entries)
		}
	}
	entries = append(entries, e)
	fmt.Println("added", e.ID)
	return saveLedger(*path, entries)
}
