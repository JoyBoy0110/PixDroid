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
