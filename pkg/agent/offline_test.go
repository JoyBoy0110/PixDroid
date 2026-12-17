package agent

import (
	"testing"
	"time"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

var offlineNow = time.Date(2026, 12, 17, 11, 41, 0, 0, time.UTC)

func TestParseOfflineAndroidActions(t *testing.T) {
	cases := []struct {
		text   string
		action string
		key    string
		want   interface{}
	}{
		{"set a timer for 5 minutes", "set_timer", "duration_seconds", 300},
		{"timer 30 seconds", "set_timer", "duration_seconds", 30},
		{"Please set a timer for an hour", "set_timer", "duration_seconds", 3600},
		{"timer for half an hour", "set_timer", "duration_seconds", 1800},
		{"טיימר ל-10 דקות", "set_timer", "duration_seconds", 600},
		{"תעשה טיימר לחצי שעה", "set_timer", "duration_seconds", 1800},
		{"טיימר לשעתיים", "set_timer", "duration_seconds", 7200},
		{"set an alarm for 7:30", "set_alarm", "hour", 7},
		{"wake me up at 6 am", "set_alarm", "hour", 6},
		{"alarm at 7 pm", "set_alarm", "hour", 19},
		{"alarm in 10 minutes", "set_timer", "duration_seconds", 600},
		{"שעון מעורר ל-6:45", "set_alarm", "hour", 6},
		{"תעיר אותי ב-7 בבוקר", "set_alarm", "hour", 7},
		{"תעיר אותי ב-8 בערב", "set_alarm", "hour", 20},
		{"turn on the flashlight", "flashlight", "enabled", true},
		{"flashlight off", "flashlight", "enabled", false},
		{"תדליק פנס", "flashlight", "enabled", true},
		{"תכבה את הפנס", "flashlight", "enabled", false},
		{"pause the music", "media_play_pause", "mode", "pause"},
		{"play music", "media_play_pause", "mode", "play"},
		{"next song", "media_next", "", nil},
		{"שיר הבא", "media_next", "", nil},
		{"תשהה את המוזיקה", "media_play_pause", "mode", "pause"},
		{"play Gradient Song", "play_music_search", "query", "gradient song"},
		{"silent mode", "set_ringer_mode", "mode", "silent"},
		{"מצב שקט", "set_ringer_mode", "mode", "silent"},
		{"do not disturb on", "set_dnd", "enabled", true},
		{"אל תפריע כבה", "set_dnd", "enabled", false},
		{"navigate to Tel Aviv", "navigate", "destination", "tel aviv"},
		{"נווט לתל אביב", "navigate", "destination", "תל אביב"},
		{"נווט לוד", "navigate", "destination", "לוד"},
		{"נווט ליבנה", "navigate", "destination", "יבנה"},
	}
	for _, c := range cases {
		t.Run(c.text, func(t *testing.T) {
			p, ok := parseOffline(c.text, offlineNow)
			require.True(t, ok, "not understood: %q", c.text)
			require.Equal(t, "android", p.Kind)
			assert.Equal(t, c.action, p.Args["action"])
			if c.key != "" {
				assert.EqualValues(t, c.want, p.Args[c.key])
			}
		})
	}
}

func TestParseOfflineCalls(t *testing.T) {
	p, ok := parseOffline("call mom", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "call", p.Kind)
	assert.Equal(t, "mom", p.Args["contact_name"])

	p, ok = parseOffline("call 0501234567", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "0501234567", p.Args["phone_number"])

	p, ok = parseOffline("תתקשר לאבא", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "אבא", p.Args["contact_name"])
	assert.Equal(t, "לאבא", p.Alt["contact_name"])
	assert.True(t, p.He)

	// A name that really starts with ל stays whole when it is short.
	p, ok = parseOffline("תתקשר ללאה", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "לאה", p.Args["contact_name"])
}

func TestParseOfflineLocalAnswers(t *testing.T) {
	p, ok := parseOffline("what time is it", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "time", p.Kind)
	assert.Equal(t, "It's 11:41.", offlineTime(offlineNow, false))
	assert.Equal(t, "השעה 11:41.", offlineTime(offlineNow, true))
	assert.Equal(t, "Thursday, December 17.", offlineDate(offlineNow, false))
	assert.Equal(t, "היום יום חמישי, 17 בדצמבר.", offlineDate(offlineNow, true))
	p, ok = parseOffline("מה השעה", offlineNow)
	require.True(t, ok)
	assert.True(t, p.He)
}

func TestParseOfflineCalendarAndApps(t *testing.T) {
	p, ok := parseOffline("what do I have today", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "calendar", p.Kind)
	assert.Equal(t, 0, p.Day)
	p, ok = parseOffline("מה יש לי מחר ביומן", offlineNow)
	require.True(t, ok)
	assert.Equal(t, 1, p.Day)
	assert.True(t, p.He)

	p, ok = parseOffline("open YouTube", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "app", p.Kind)
	assert.Equal(t, "youtube", p.Name)
	p, ok = parseOffline("פתח את וואטסאפ", offlineNow)
	require.True(t, ok)
	assert.Equal(t, "whatsapp", p.Name)
}

func TestParseOfflineLeavesConversationToTheModel(t *testing.T) {
	for _, text := range []string{
		"", "how are you today", "write me a poem about the sea", "what is the capital of France",
		"send naorbend@gmail.com a mail saying sup", "מה דעתך על הסרט הזה", "timer", "alarm", "call",
		"summarize the news and then set a timer for five minutes after that and also remind me about the long meeting tomorrow",
	} {
		_, ok := parseOffline(text, offlineNow)
		assert.False(t, ok, "should not guess: %q", text)
	}
}

func TestOfflineEventsHebrew(t *testing.T) {
	ev := []cardEvent{{Title: "חופשה", Start: "2026-12-17T00:00:00", AllDay: true}, {Title: "סרט", Start: "2026-12-17T17:30:00"}}
	got := offlineEvents(ev, 0, true)
	assert.Contains(t, got, "יש לך 2 אירועים היום")
	assert.Contains(t, got, "חופשה, כל היום")
	assert.Contains(t, got, "סרט, ב-17:30")
	assert.Equal(t, "Nothing on your calendar today.", offlineEvents(nil, 0, false))
}

func TestPickLaunchable(t *testing.T) {
	res := "Found 3 app(s) matching \"youtube\":\nYouTube (com.google.android.youtube) [launchable] [system]\nYouTube Music (com.google.android.apps.youtube.music) [launchable]\nYouTube Kids (com.google.android.apps.youtube.mango)"
	pkg, label, ok := pickLaunchable(res, "youtube")
	require.True(t, ok)
	assert.Equal(t, "com.google.android.youtube", pkg)
	assert.Equal(t, "YouTube", label)
	_, _, ok = pickLaunchable("No apps found matching \"x\"", "x")
	assert.False(t, ok)
}

func TestIsModelFailure(t *testing.T) {
	assert.True(t, isModelFailure(assert.AnError) == false)
	assert.True(t, isModelFailure(errString("LLM call failed after retries: boom")))
	assert.False(t, isModelFailure(nil))
}

type errString string

func (e errString) Error() string { return string(e) }
