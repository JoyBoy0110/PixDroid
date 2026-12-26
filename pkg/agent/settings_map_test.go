package agent

import (
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

func TestSettingReply(t *testing.T) {
	for q, want := range map[string]string{
		"where is the setting for hide backend notifications": "Hide the background service notification",
		"Where do I hide the listening notification?":         "Hide the listening notification",
		"how do I change the voice":                           "Preferences > Voice",
		"where can I turn off the daily brief pop-up":         "Pop-up when I unlock my phone",
		"how do I change the accent colour?":                  "Accent colour",
		"איפה ההגדרה של מצב כהה":                              "Look > Theme",
		"איך מסתירים את התראת הרקע":                           "Hide the background service notification",
	} {
		got, ok := settingReply(q)
		assert.True(t, ok, q)
		assert.Contains(t, got, want, q)
	}
	for _, q := range []string{"where is the nearest gas station", "where is my calendar event", "how do I set an alarm", "change the voice of the story", "where did I leave my phone"} {
		got, ok := settingReply(q)
		assert.False(t, ok, "%s -> %s", q, got)
	}
}

func TestSettingsMapMatchesTheApp(t *testing.T) {
	var app strings.Builder
	require.NoError(t, filepath.Walk("../../android", func(p string, info os.FileInfo, err error) error {
		if err == nil && strings.HasSuffix(p, ".kt") && strings.Contains(p, "src/main") {
			b, err := os.ReadFile(p)
			app.Write(b)
			return err
		}
		return err
	}))
	for _, s := range settingsMap {
		if s.label != "" {
			assert.Contains(t, app.String(), "\""+s.label+"\"", s.section)
		}
	}
}

func TestSettingReplyWakeUpNotification(t *testing.T) {
	got, ok := settingReply("where can I hide wake up notification")
	if !ok || !strings.Contains(got, "Hide the listening notification") {
		t.Fatalf("got %q, %v", got, ok)
	}
}
