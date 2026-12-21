package providers

import "testing"

func TestOldPicturesAreSentAsPlainText(t *testing.T) {
	img := []string{"data:image/png;base64,AA"}
	msgs := []Message{
		{Role: "system", Content: "s"},
		{Role: "user", Content: "add this to my calendar\n[Image: /m/1.png]", Media: img},
		{Role: "assistant", Content: "done"},
		{Role: "user", Content: "thanks"},
		{Role: "assistant", Content: "ok"},
		{Role: "user", Content: "what do I have on the 31st"},
	}
	out := convertMessagesToAnyLLM(msgs)
	for i, m := range out {
		if _, ok := m.Content.(string); !ok {
			t.Fatalf("message %d is not plain text: %T", i, m.Content)
		}
	}
	recent := append([]Message{}, msgs[:5]...)
	recent = append(recent, Message{Role: "user", Content: "look", Media: img})
	if _, ok := convertMessagesToAnyLLM(recent)[5].Content.(string); ok {
		t.Fatal("the newest picture must stay a picture")
	}
}
