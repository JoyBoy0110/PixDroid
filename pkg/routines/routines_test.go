package routines

import (
	"testing"
	"time"
)

func TestMatchAndResolve(t *testing.T) {
	s := NewStore(t.TempDir())
	if err := s.Save([]Routine{{Name: "Good night", Phrases: []string{"לילה טוב"}, Instructions: "Set an alarm for 07:00"}}); err != nil {
		t.Fatal(err)
	}
	for _, in := range []string{"good night", "  Good NIGHT! ", "לילה טוב"} {
		if _, ok := s.Resolve(in); !ok {
			t.Fatalf("%q should match", in)
		}
	}
	for _, in := range []string{"good night to you my friend", "", "night"} {
		if _, ok := s.Resolve(in); ok {
			t.Fatalf("%q must not match", in)
		}
	}
}

func TestValidate(t *testing.T) {
	cases := [][]Routine{
		{{Name: "", Instructions: "x"}},
		{{Name: "a", Instructions: ""}},
		{{Name: "a", Instructions: "x", Time: "25:99"}},
		{{Name: "A", Instructions: "x"}, {Name: "a!", Instructions: "y"}},
	}
	for i, c := range cases {
		if _, err := Validate(c); err == nil {
			t.Fatalf("case %d should fail", i)
		}
	}
}

func TestDueNowRunsOncePerDay(t *testing.T) {
	s := NewStore(t.TempDir())
	_ = s.Save([]Routine{{Name: "Morning", Instructions: "x", Time: "07:30"}, {Name: "Manual", Instructions: "y"}})
	s.Now = func() time.Time { return time.Date(2026, 12, 17, 7, 29, 0, 0, time.Local) }
	if len(s.DueNow()) != 0 {
		t.Fatal("too early")
	}
	s.Now = func() time.Time { return time.Date(2026, 12, 17, 7, 31, 0, 0, time.Local) }
	if d := s.DueNow(); len(d) != 1 || d[0].Name != "Morning" {
		t.Fatalf("%v", d)
	}
	if len(s.DueNow()) != 0 {
		t.Fatal("must not repeat the same day")
	}
	s.Now = func() time.Time { return time.Date(2026, 12, 18, 7, 31, 0, 0, time.Local) }
	if len(s.DueNow()) != 1 {
		t.Fatal("next day runs again")
	}
}
