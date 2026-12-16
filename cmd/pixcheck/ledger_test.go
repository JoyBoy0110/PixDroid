package main

import (
	"os"
	"strings"
	"testing"
)

// The ledger is the memory of every bug fixed so far; keep it well formed.
func TestLedgerIsWellFormed(t *testing.T) {
	entries, err := loadLedger("../../tests/regressions.json")
	if err != nil {
		t.Fatal(err)
	}
	ver, _ := os.ReadFile("../../VERSION")
	current := strings.TrimSpace(string(ver))
	seen := map[string]bool{}
	for _, e := range entries {
		if e.ID == "" || e.Version == "" || e.Title == "" || e.Cause == "" || e.Expect == "" {
			t.Errorf("%q: id, version, title, cause and expect are all required", e.ID)
		}
		if seen[e.ID] {
			t.Errorf("duplicate id %q", e.ID)
		}
		seen[e.ID] = true
		if cmpVersion(e.Version, current) > 0 {
			t.Errorf("%s: version %s is newer than VERSION %s", e.ID, e.Version, current)
		}
		if e.GoTest == "" && e.Scenario == nil && e.SelfTest == "" {
			t.Errorf("%s: every entry needs a go_test, a scenario or a selftest so the bug cannot return unseen", e.ID)
		}
		if e.Scenario != nil && e.Scenario.Send == "" {
			t.Errorf("%s: scenario without a message", e.ID)
		}
	}
}

// cmpVersion compares dotted numeric versions.
func cmpVersion(a, b string) int {
	pa, pb := strings.Split(a, "."), strings.Split(b, ".")
	for i := 0; i < 3; i++ {
		var x, y int
		if i < len(pa) {
			x = atoi(pa[i])
		}
		if i < len(pb) {
			y = atoi(pb[i])
		}
		if x != y {
			if x < y {
				return -1
			}
			return 1
		}
	}
	return 0
}

func atoi(s string) int {
	n := 0
	for _, c := range s {
		if c < '0' || c > '9' {
			break
		}
		n = n*10 + int(c-'0')
	}
	return n
}
