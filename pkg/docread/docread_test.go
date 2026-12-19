package docread

import (
	"archive/zip"
	"bytes"
	"strings"
	"testing"
)

func TestDocxText(t *testing.T) {
	var buf bytes.Buffer
	zw := zip.NewWriter(&buf)
	w, _ := zw.Create("word/document.xml")
	w.Write([]byte(`<w:document><w:body><w:p><w:r><w:t>Meeting with Dana</w:t></w:r></w:p><w:p><w:r><w:t>Sunday 20 Dec 10:00 &amp; coffee</w:t></w:r></w:p></w:body></w:document>`))
	zw.Close()
	got, err := Text("invite.docx", "", buf.Bytes())
	if err != nil || !strings.Contains(got, "Meeting with Dana\nSunday 20 Dec 10:00 & coffee") {
		t.Fatalf("%q %v", got, err)
	}
}

func TestICSIsUnfoldedAndTextFilesPass(t *testing.T) {
	ics := "BEGIN:VEVENT\r\nSUMMARY:Dentist\r\nDESCRIPTION:Bring the\r\n  forms\r\nEND:VEVENT\r\n"
	got, err := Text("a.ics", "text/calendar", []byte(ics))
	if err != nil || !strings.Contains(got, "DESCRIPTION:Bring the forms") {
		t.Fatalf("%q %v", got, err)
	}
	if got, _ := Text("n.txt", "", []byte("hello")); got != "hello" {
		t.Fatal(got)
	}
	if _, err := Text("x.bin", "application/octet-stream", []byte{0, 1, 2}); err == nil {
		t.Fatal("binary should be refused")
	}
}

func TestIsImage(t *testing.T) {
	if !IsImage("t.PNG", "") || !IsImage("x", "image/jpeg") || IsImage("a.pdf", "application/pdf") {
		t.Fatal("IsImage")
	}
}
