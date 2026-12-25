package tools

import (
	"strings"
	"testing"
)

func TestTrackingNumber(t *testing.T) {
	for text, want := range map[string]string{
		"Package RS1361819056Y has been delivered":  "RS1361819056Y",
		"Your item RR123456785IL arrived":           "RR123456785IL",
		"Shipped with UPS 1Z999AA10123456784 today": "1Z999AA10123456784",
		"מספר משלוח: 1234567890":                    "1234567890",
		"Item RR123456780IL (bad check digit)":      "",
		"KSP הזמנתך מס' 961390486 נארזה":            "",
		"Your code is 493021, call 0521234567":      "",
		"tracking number: ABCDEFGHIJ":               "",
	} {
		if got := trackingNumber(text); got != want {
			t.Errorf("%q -> %q, want %q", text, got, want)
		}
	}
}

func TestBackupListSkipsShopAndRepeats(t *testing.T) {
	found := []parcel{
		{"email", "Package RS1361819056Y delivered", "Package RS1361819056Y delivered"},
		{"email", "Package RS1361819056Y shipped", "Package RS1361819056Y shipped"},
		{"email", "Package RN0047707326Y delivered", "Package RN0047707326Y delivered"},
		{"notification", "KSP: החבילה בדרך", "KSP: החבילה בדרך"},
		{"notification", "Bank: your code is 1234", "Bank: your code is 1234"},
	}
	got := backupList(found, `{"tracking":"RN0047707326Y"}`, "")
	if strings.Count(got, "\n") != 2 || !strings.Contains(got, "delivered | tracking RS1361819056Y") || !strings.Contains(got, "החבילה") {
		t.Fatal(got)
	}
}
