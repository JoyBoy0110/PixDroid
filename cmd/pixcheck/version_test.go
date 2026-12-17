package main

import (
	"os"
	"os/exec"
	"strings"
	"testing"
)

// A fix that is pushed under the VERSION that already shipped never gets built: the release workflow only
// runs when VERSION changes. This is what happened to "separate events for Wednesday and Thursday" in 3.12.2.
func TestVersionBumpedWhenCodeChanged(t *testing.T) {
	git := func(args ...string) (string, error) {
		out, err := exec.Command("git", args...).Output()
		return strings.TrimSpace(string(out)), err
	}
	ref := "origin/main"
	pushed, err := git("show", ref+":VERSION")
	if err != nil { // a clone without remote branches: ask the remote
		if _, ferr := git("fetch", "-q", "origin", "main"); ferr != nil {
			t.Skip("cannot reach origin to compare with")
		}
		ref = "FETCH_HEAD"
		if pushed, err = git("show", ref+":VERSION"); err != nil {
			t.Skip("no pushed VERSION to compare with")
		}
	}
	mine, err := os.ReadFile("../../VERSION")
	if err != nil {
		t.Fatal(err)
	}
	if strings.TrimSpace(string(mine)) != pushed {
		return
	}
	changed, _ := git("diff", "--name-only", ref)
	for _, f := range strings.Fields(changed) {
		if strings.HasPrefix(f, "pkg/") || strings.HasPrefix(f, "cmd/") || strings.HasPrefix(f, "workspace/") ||
			(strings.HasPrefix(f, "android/") && (strings.HasSuffix(f, ".kt") || strings.HasSuffix(f, ".xml") || strings.HasSuffix(f, ".kts"))) {
			t.Fatalf("%s changed but VERSION is still %s (already pushed): bump VERSION or the APK is never built", f, pushed)
		}
	}
}
