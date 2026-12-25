package main

import (
	"os"
	"os/exec"
	"regexp"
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

// The Updates window shows the changelog from a copy of the README sections that ships inside the app.
// Run scripts/gen-changelog.py after editing the README.
func TestChangelogAssetMatchesReadme(t *testing.T) {
	readme, err := os.ReadFile("../../README.md")
	if err != nil {
		t.Fatal(err)
	}
	asset, err := os.ReadFile("../../android/app/src/main/assets/changelog.md")
	if err != nil {
		t.Fatal(err)
	}
	head := regexp.MustCompile(`^#{1,6} `)
	ver := regexp.MustCompile(`^### \d+\.\d+(\.\d+)?\s*$`)
	var out []string
	keep := false
	for _, l := range strings.Split(string(readme), "\n") {
		if head.MatchString(l) {
			keep = ver.MatchString(l)
		}
		if keep {
			out = append(out, l)
		}
	}
	want := strings.TrimRight(strings.Join(out, "\n"), "\n") + "\n"
	if string(asset) != want {
		t.Fatal("android/app/src/main/assets/changelog.md is out of date: run scripts/gen-changelog.py")
	}
}

// The in-app updater and changelog must ask the repository that publishes the releases.
func TestAppUsesCurrentRepo(t *testing.T) {
	for _, f := range []string{"Updater.kt", "Changelog.kt"} {
		src, err := os.ReadFile("../../android/app/src/main/java/io/pixdroid/prefs/" + f)
		if err != nil {
			t.Fatal(err)
		}
		if !strings.Contains(string(src), "api.github.com/repos/PixonLabs/PixDroid/releases") {
			t.Fatalf("%s does not point at PixonLabs/PixDroid", f)
		}
	}
}

// The character must keep a body choice and all its expressions.
func TestWinkCharacterIsShipped(t *testing.T) {
	const dir = "../../android/core/ui/src/main/java/io/pixdroid/core/ui/component/"
	for file, wants := range map[string][]string{
		"MascotStyle.kt":       {"enum class MascotBody", `"nimbus"`, `"lifted"`},
		"PixMascot.kt":         {"Speaking, Surprised, Confused, Sorry, Sleeping, Love"},
		"MascotAccessories.kt": {"private val MascotBody.fit", "fun DrawScope.sproutCrown"},
	} {
		src, err := os.ReadFile(dir + file)
		if err != nil {
			t.Fatal(err)
		}
		for _, w := range wants {
			if !strings.Contains(string(src), w) {
				t.Fatalf("%s lost %s", file, w)
			}
		}
	}
}

// Both phone bugs are one line each, so keep a guard on them.
func TestOverlayReplyAndWakeFixes(t *testing.T) {
	for file, want := range map[string]string{
		"core/data/src/main/java/io/pixdroid/core/data/repository/AssistantConnectionImpl.kt": `"delta_end" -> _partialText.value = ""`,
		"app/src/main/java/io/pixdroid/wake/WakeEngine.kt":                                    "phonetic(spoken[it].word) == phonetic(target[it])",
	} {
		src, err := os.ReadFile("../../android/" + file)
		if err != nil {
			t.Fatal(err)
		}
		if !strings.Contains(string(src), want) {
			t.Fatalf("%s lost %s", file, want)
		}
	}
}

func TestBugReportListsHiddenFailures(t *testing.T) {
	const dir = "../../android/feature/chat/src/main/java/io/pixdroid/feature/chat/"
	for file, want := range map[string]string{"HandOff.kt": "ReportCheck.problems(log)", "ReportCheck.kt": "Check the skills you have available"} {
		src, err := os.ReadFile(dir + file)
		if err != nil {
			t.Fatal(err)
		}
		if !strings.Contains(string(src), want) {
			t.Fatalf("%s lost %s", file, want)
		}
	}
}

// App events carry a date, and a report skips those recorded before the last app update.
func TestBugReportSkipsOlderVersions(t *testing.T) {
	const dir = "../../android/"
	for file, want := range map[string]string{
		"app/src/main/java/io/pixdroid/AppLog.kt":                            `"MM-dd HH:mm:ss.SSS"`,
		"feature/chat/src/main/java/io/pixdroid/feature/chat/ReportCheck.kt": `"MY_PACKAGE_REPLACED" in it`,
		"app/src/main/java/io/pixdroid/reminders/ReminderScheduler.kt":       `"re-arming reminders after ${intent.action}"`,
	} {
		src, err := os.ReadFile(dir + file)
		if err != nil {
			t.Fatal(err)
		}
		if !strings.Contains(string(src), want) {
			t.Fatalf("%s lost %s", file, want)
		}
	}
}
