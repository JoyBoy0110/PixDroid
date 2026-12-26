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

func TestParseOfflineReminders(t *testing.T) {
	// offlineNow is Thursday 2026-12-17 11:41.
	cases := []struct {
		text   string
		reText string
		key    string
		want   interface{}
		repeat interface{}
	}{
		{"remind me to call mom at 5 pm", "call mom", "time", "2026-12-17T17:00:00", nil},
		{"remind me in two minutes to put pants in my bag", "put pants in my bag", "in_minutes", 2, nil},
		{"remind me to put pants in my bag in two minutes", "put pants in my bag", "in_minutes", 2, nil},
		{"remind me in 2 minutes call mom", "call mom", "in_minutes", 2, nil},
		{"set a reminder for two minutes to call mom", "call mom", "in_minutes", 2, nil},
		{"set a reminder for 2 minutes", "Reminder", "in_minutes", 2, nil},
		{"remind me in half an hour to stretch", "stretch", "in_minutes", 30, nil},
		{"remind me in 1 hour and 30 minutes to stretch", "stretch", "in_minutes", 90, nil},
		{"תזכיר לי בעוד 2 דקות להתקשר", "להתקשר", "in_minutes", 2, nil},
		{"reminder of the 2 minutes saying walking", "walking", "in_minutes", 2, nil},
		{"reminder in 2 minutes saying walking", "walking", "in_minutes", 2, nil},
		{"set a reminder of 2 minutes saying walking", "walking", "in_minutes", 2, nil},
		{"remind me in 1 minutes", "Reminder", "in_minutes", 1, nil},
		{"remind me in 1 minute", "Reminder", "in_minutes", 1, nil},
		{"set a reminder to 5 minutes", "Reminder", "in_minutes", 5, nil},
		{"set a reminder in 10 minutes to check the oven", "check the oven", "in_minutes", 10, nil},
		{"can you set reminder for 3 pm to get ready for the movie", "get ready for the movie", "time", "2026-12-17T15:00:00", nil},
		{"set a reminder for 5 pm", "Reminder", "time", "2026-12-17T17:00:00", nil},
		{"remind me to take out the trash in 20 minutes", "take out the trash", "in_minutes", 20, nil},
		{"remind me to call the bank tomorrow at 9", "call the bank", "time", "2026-12-18T09:00:00", nil},
		{"remind me tomorrow morning to buy milk", "buy milk", "time", "2026-12-18T09:00:00", nil},
		{"remind me to feed the dog every day at 7:30 am", "feed the dog", "time", "2026-12-18T07:30:00", "daily"},
		{"remind me to file my report every friday at 4 pm", "file my report", "time", "2026-12-18T16:00:00", "weekly"},
		{"remind me to stretch at 9 am", "stretch", "time", "2026-12-18T09:00:00", nil},
		{"תזכיר לי להתקשר לאמא בעוד 10 דקות", "להתקשר לאמא", "in_minutes", 10, nil},
		{"תזכיר לי לקנות חלב מחר ב-8", "לקנות חלב", "time", "2026-12-18T08:00:00", nil},
		{"תזכיר לי לשלם חשבון כל יום ב-9", "לשלם חשבון", "time", "2026-12-18T09:00:00", "daily"},
	}
	for _, c := range cases {
		t.Run(c.text, func(t *testing.T) {
			p, ok := parseOffline(c.text, offlineNow)
			require.True(t, ok, "not understood: %q", c.text)
			assert.Equal(t, "set_reminder", p.Args["action"])
			assert.Equal(t, c.reText, p.Args["text"])
			assert.EqualValues(t, c.want, p.Args[c.key])
			assert.Equal(t, c.repeat, p.Args["repeat"])
		})
	}
	// Without a time the model has to ask, so the offline engine stays out of it.
	for _, text := range []string{"remind me to call mom", "remind me", "תזכיר לי לקנות חלב"} {
		_, ok := parseOffline(text, offlineNow)
		assert.False(t, ok, text)
	}
	p, _ := parseOffline("remind me to call mom at 5 pm", offlineNow)
	assert.Equal(t, "Reminder set: call mom.", offlineConfirm(p))
}

func TestParseMath(t *testing.T) {
	cases := []struct {
		in   string
		want string
		ok   bool
	}{
		{"what is 15% of 240", "36", true},
		{"what's 12 times 7", "84", true},
		{"calculate 5 plus 3", "8", true},
		{"how much is 100 divided by 4", "25", true},
		{"12*7", "84", true},
		{"2 + 3 * 4", "14", true},
		{"(2 + 3) * 4", "20", true},
		{"square root of 144", "12", true},
		{"what is 9 squared", "81", true},
		{"what is 10 / 3", "3.33333333", true},
		{"כמה זה 5 ועוד 3", "8", true},
		{"כמה זה 20 אחוז מ 300", "60", true},
		{"what is 5 divided by 0", "", false},
		{"what is 5", "", false},
		{"what is the capital of france", "", false},
		{"call mom 5 plus 3", "", false},
		{"remind me in 5 minutes", "", false},
	}
	for _, c := range cases {
		got, ok := parseMath(offlineNorm(c.in))
		if ok != c.ok || got != c.want {
			t.Errorf("parseMath(%q) = %q,%v want %q,%v", c.in, got, ok, c.want, c.ok)
		}
	}
	p, ok := parseOffline("what is 6 times 7", offlineNow)
	if !ok || p.Kind != "math" || offlineConfirm(p) != "The answer is 42." {
		t.Errorf("math plan: %+v ok=%v", p, ok)
	}
}

func TestFastAllowed(t *testing.T) {
	for in, want := range map[string]bool{
		"what is 2 plus 2":           true,
		"remind me in 5 minutes":     true,
		"set a timer for 10 minutes": true,
		"turn on the flashlight":     true,
		"open instagram":             true,
		"call mom":                   false,
		"navigate to tel aviv":       false,
		"what do i have today":       false,
		"play some jazz":             false,
	} {
		p, ok := parseOffline(in, offlineNow)
		if got := ok && fastAllowed(p); got != want {
			t.Errorf("fastAllowed(%q) = %v want %v (plan %+v ok=%v)", in, got, want, p, ok)
		}
	}
}

func TestFastLaneLeavesQuestionsAndCancelsToTheModel(t *testing.T) {
	for _, s := range []string{
		"delete my 7 am alarm", "did i set an alarm for 7?", "cancel the 10 minute timer", "who invented the flashlight",
		"is the flashlight on?", "why is my phone in silent mode", "explain what dnd means", "what's today's weather",
		"what time is it in tokyo", "turn on the flashlight and call mom",
	} {
		if p, ok := parseOffline(s, time.Now()); ok {
			t.Errorf("%q was handled without the model: %+v", s, p)
		}
	}
	for _, s := range []string{"set an alarm for coffee at 7", "set an alarm for the office at 8"} {
		if p, ok := parseOffline(s, time.Now()); !ok || p.What != "set_alarm" {
			t.Errorf("%q = %+v, want set_alarm", s, p)
		}
	}
}
