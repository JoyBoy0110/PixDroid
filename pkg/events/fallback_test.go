package events

import "testing"

func TestAdvertsDoNotBecomeEventsWithoutAModel(t *testing.T) {
	for _, s := range []string{"50% off, ends tomorrow!", "Your bank statement for 01/12/2026 is ready"} {
		if e := fallback(s, thu); e.IsEvent {
			t.Errorf("%q became %+v", s, e)
		}
	}
	if !fallback("Meeting tomorrow at 5 pm", thu).IsEvent {
		t.Error("a real meeting was dropped")
	}
}
