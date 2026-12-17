package main

import (
	"encoding/json"
	"flag"
	"fmt"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/gorilla/websocket"
)

type result struct {
	Entry   Entry
	Kind    string // scenario | go_test
	Pass    bool
	Skipped string
	Detail  string
	Took    time.Duration
}

func freePort() int {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0
	}
	defer ln.Close()
	return ln.Addr().(*net.TCPAddr).Port
}

// backend is a throwaway PixDroid process with its own HOME.
type backend struct {
	cmd   *exec.Cmd
	home  string
	wsURL string
	log   string
}

func startBackend(binary, baseURL, model, apiKey string) (*backend, error) {
	home, err := os.MkdirTemp("", "pixcheck-home-")
	if err != nil {
		return nil, err
	}
	if err := os.MkdirAll(filepath.Join(home, ".pixdroid"), 0o755); err != nil {
		return nil, err
	}
	wsPort, gwPort := freePort(), freePort()
	cfg := config.DefaultConfig()
	cfg.LLM.Model, cfg.LLM.APIKey, cfg.LLM.BaseURL = model, apiKey, baseURL
	cfg.Channels.WebSocket.Enabled = true
	cfg.Channels.WebSocket.Host, cfg.Channels.WebSocket.Port, cfg.Channels.WebSocket.Path = "127.0.0.1", wsPort, "/ws"
	cfg.Gateway.Port = gwPort
	cfg.RateLimits.MaxRequestsPerMinute = 0 // scenarios send many messages quickly
	// The app switches these on as permissions are granted; the pretend phone has them all.
	cfg.Tools.Android.Contacts.Enabled = true
	cfg.Tools.Android.Communication.Enabled = true
	cfg.Tools.Android.Notifications.Enabled = true
	if err := config.SaveConfig(filepath.Join(home, ".pixdroid", "config.json"), cfg); err != nil {
		return nil, err
	}
	b := &backend{home: home, wsURL: fmt.Sprintf("ws://127.0.0.1:%d/ws?client_id=pixcheck&client_type=main&locale=en", wsPort), log: filepath.Join(home, "backend.log")}
	logf, _ := os.Create(b.log)
	b.cmd = exec.Command(binary, "gateway")
	b.cmd.Env = append(os.Environ(), "HOME="+home)
	b.cmd.Stdout, b.cmd.Stderr = logf, logf
	if err := b.cmd.Start(); err != nil {
		return nil, err
	}
	for i := 0; i < 60; i++ {
		if c, err := net.DialTimeout("tcp", fmt.Sprintf("127.0.0.1:%d", wsPort), 200*time.Millisecond); err == nil {
			_ = c.Close()
			time.Sleep(300 * time.Millisecond)
			return b, nil
		}
		time.Sleep(250 * time.Millisecond)
	}
	b.stop()
	return nil, fmt.Errorf("backend did not start, see %s", b.log)
}

func (b *backend) stop() {
	if b.cmd != nil && b.cmd.Process != nil {
		_ = b.cmd.Process.Kill()
		_, _ = b.cmd.Process.Wait()
	}
}

type wsMsg struct {
	Content string `json:"content"`
	Type    string `json:"type"`
}

// chat sends one message as the phone would, answers device tool requests like a phone, and returns
// the final reply and the device actions that were requested.
func chat(wsURL, text, mode string, phone map[string]string, timeout time.Duration) (reply string, actions []string, err error) {
	conn, _, err := websocket.DefaultDialer.Dial(wsURL, nil)
	if err != nil {
		return "", nil, err
	}
	defer conn.Close()
	out, _ := json.Marshal(map[string]interface{}{"content": text, "input_mode": mode, "conversation": "pixcheck"})
	if err := conn.WriteMessage(websocket.TextMessage, out); err != nil {
		return "", nil, err
	}
	var deltas strings.Builder
	deadline := time.Now().Add(timeout)
	for {
		_ = conn.SetReadDeadline(deadline)
		_, raw, err := conn.ReadMessage()
		if err != nil {
			if deltas.Len() > 0 {
				return deltas.String(), actions, nil
			}
			return "", actions, fmt.Errorf("no reply within %s", timeout)
		}
		var m wsMsg
		if json.Unmarshal(raw, &m) != nil {
			continue
		}
		switch m.Type {
		case "tool_request":
			var req struct {
				RequestID string                 `json:"request_id"`
				Action    string                 `json:"action"`
				Params    map[string]interface{} `json:"params"`
			}
			if json.Unmarshal([]byte(m.Content), &req) != nil {
				continue
			}
			actions = append(actions, req.Action)
			answer := "OK"
			if a, ok := phone[req.Action]; ok {
				answer = a
			}
			resp, _ := json.Marshal(map[string]interface{}{"type": "tool_response", "request_id": req.RequestID, "content": answer})
			_ = conn.WriteMessage(websocket.TextMessage, resp)
		case "delta":
			deltas.WriteString(m.Content)
		case "", "message", "error":
			if strings.TrimSpace(m.Content) != "" {
				return m.Content, actions, nil
			}
		}
	}
}

func contains(list []string, s string) bool {
	for _, x := range list {
		if x == s {
			return true
		}
	}
	return false
}

func check(sc *Scenario, reply string, actions []string, took time.Duration, llmCalls int64) []string {
	var bad []string
	low := strings.ToLower(reply)
	for _, s := range sc.Expect.ReplyContains {
		if !strings.Contains(low, strings.ToLower(s)) {
			bad = append(bad, fmt.Sprintf("reply lacks %q", s))
		}
	}
	for _, s := range sc.Expect.ReplyNotContains {
		if strings.Contains(low, strings.ToLower(s)) {
			bad = append(bad, fmt.Sprintf("reply contains %q", s))
		}
	}
	for _, s := range sc.Expect.ToolsInclude {
		if !contains(actions, s) {
			bad = append(bad, fmt.Sprintf("tool %q was not used (used %v)", s, actions))
		}
	}
	for _, s := range sc.Expect.ToolsExclude {
		if contains(actions, s) {
			bad = append(bad, fmt.Sprintf("tool %q must not be used", s))
		}
	}
	if sc.Expect.NoLLM && llmCalls > 0 {
		bad = append(bad, fmt.Sprintf("used the model %d time(s); should be answered by the app with zero tokens", llmCalls))
	}
	if sc.Expect.MaxSeconds > 0 && took > time.Duration(sc.Expect.MaxSeconds)*time.Second {
		bad = append(bad, fmt.Sprintf("took %s (limit %ds)", took.Round(time.Millisecond), sc.Expect.MaxSeconds))
	}
	return bad
}

func runGoTest(name string) (bool, string) {
	out, err := exec.Command("go", "test", "./pkg/...", "-run", "^("+name+")$", "-count=1").CombinedOutput()
	if err != nil {
		return false, strings.TrimSpace(tail(string(out), 600))
	}
	if !strings.Contains(string(out), "ok") {
		return false, "test not found: " + name
	}
	return true, ""
}

func tail(s string, n int) string {
	if len(s) > n {
		return s[len(s)-n:]
	}
	return s
}

func cmdRun(args []string) error {
	fs := flag.NewFlagSet("run", flag.ExitOnError)
	ledger := fs.String("ledger", "tests/regressions.json", "ledger file")
	binary := fs.String("binary", "build/pixdroid", "backend binary")
	live := fs.Bool("live", false, "also run scenarios that need a real model")
	only := fs.String("only", "", "comma list of ids")
	report := fs.String("report", "tests/last-run.md", "markdown report ('' to skip)")
	_ = fs.Parse(args)

	entries, err := loadLedger(*ledger)
	if err != nil {
		return err
	}
	want := map[string]bool{}
	for _, id := range splitList(*only) {
		want[id] = true
	}

	mock, err := newMock()
	if err != nil {
		return err
	}
	defer mock.Close()
	offline, err := startBackend(*binary, "http://"+mock.Addr+"/v1", "openai/mock", "x")
	if err != nil {
		return err
	}
	defer offline.stop()

	var liveBE *backend
	if *live {
		key, model, base := os.Getenv("PIXCHECK_API_KEY"), os.Getenv("PIXCHECK_MODEL"), os.Getenv("PIXCHECK_BASE_URL")
		if key == "" || model == "" {
			return fmt.Errorf("--live needs PIXCHECK_API_KEY and PIXCHECK_MODEL (and PIXCHECK_BASE_URL for Groq/OpenRouter...)")
		}
		if liveBE, err = startBackend(*binary, base, model, key); err != nil {
			return err
		}
		defer liveBE.stop()
	}

	var results []result
	for _, e := range entries {
		if len(want) > 0 && !want[e.ID] {
			continue
		}
		if e.GoTest != "" {
			t0 := time.Now()
			ok, detail := runGoTest(e.GoTest)
			results = append(results, result{Entry: e, Kind: "go test " + e.GoTest, Pass: ok, Detail: detail, Took: time.Since(t0)})
		}
		if e.Scenario == nil {
			continue
		}
		sc := e.Scenario
		be := offline
		if sc.Live {
			if liveBE == nil {
				results = append(results, result{Entry: e, Kind: "scenario", Skipped: "needs a real model (run with --live)"})
				continue
			}
			be = liveBE
		}
		mock.setScript(sc.Mock)
		t0 := time.Now()
		timeout := 60 * time.Second
		if sc.Live {
			timeout = 120 * time.Second
		}
		reply, actions, cerr := chat(be.wsURL, sc.Send, modeOf(sc), sc.Phone, timeout)
		took := time.Since(t0)
		r := result{Entry: e, Kind: "scenario " + fmt.Sprintf("%q", sc.Send), Took: took}
		if cerr != nil {
			r.Detail = cerr.Error()
		} else if bad := check(sc, reply, actions, took, mock.calls.Load()); len(bad) > 0 {
			r.Detail = strings.Join(bad, "; ") + " | reply: " + tail(strings.ReplaceAll(reply, "\n", " "), 200)
		} else {
			r.Pass = true
		}
		results = append(results, r)
	}
	return printReport(results, *report)
}

func printReport(results []result, path string) error {
	var sb strings.Builder
	pass, fail, skip := 0, 0, 0
	sb.WriteString("# PixDroid regression run\n\n")
	sb.WriteString(fmt.Sprintf("Run at %s\n\n| Result | Version | Fix | Check | Detail |\n|---|---|---|---|---|\n", time.Now().Format("2006-01-02 15:04")))
	for _, r := range results {
		mark := "PASS"
		switch {
		case r.Skipped != "":
			mark, skip = "skip", skip+1
		case r.Pass:
			pass++
		default:
			mark, fail = "**FAIL**", fail+1
		}
		d := r.Detail
		if r.Skipped != "" {
			d = r.Skipped
		}
		sb.WriteString(fmt.Sprintf("| %s | %s | %s | %s | %s |\n", mark, r.Entry.Version, r.Entry.ID, strings.ReplaceAll(r.Kind, "|", "/"), strings.ReplaceAll(d, "|", "/")))
		fmt.Printf("%-5s %-7s %-28s %s %s\n", strings.Trim(mark, "*"), r.Entry.Version, r.Entry.ID, r.Kind, d)
	}
	sum := fmt.Sprintf("\n%d passed, %d failed, %d skipped\n", pass, fail, skip)
	sb.WriteString(sum)
	fmt.Print(sum)
	if path != "" {
		_ = os.WriteFile(path, []byte(sb.String()), 0o644)
	}
	if fail > 0 {
		return fmt.Errorf("%d regression(s) failed", fail)
	}
	return nil
}

func modeOf(sc *Scenario) string {
	if sc.Mode == "" {
		return "text"
	}
	return sc.Mode
}
