package channels

import "testing"

func TestSplitChatIDAndCleanConversation(t *testing.T) {
	base, conv := splitChatID("ws:abc#daily-review")
	if base != "ws:abc" || conv != "daily-review" {
		t.Fatalf("got %q %q", base, conv)
	}
	base, conv = splitChatID("ws:abc")
	if base != "ws:abc" || conv != "" {
		t.Fatalf("got %q %q", base, conv)
	}
	if got := cleanConversation("a#b/c d-1_2"); got != "abcd-1_2" {
		t.Fatalf("cleanConversation = %q", got)
	}
}

func TestAsksForDailyBrief(t *testing.T) {
	for _, s := range []string{"sh me my daily brief", "show me my daily brief", "Daily recap please", "brief me", "my briefing"} {
		if !asksForDailyBrief(s) {
			t.Errorf("%q should match", s)
		}
	}
	for _, s := range []string{"what is the weather", "write a report about whales for my class, it should be about 500 words long and cover migration", "hello"} {
		if asksForDailyBrief(s) {
			t.Errorf("%q should not match", s)
		}
	}
}
