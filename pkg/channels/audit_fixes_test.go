package channels

import (
	"encoding/base64"
	"testing"
)

func TestPicturesAreLabelledByContent(t *testing.T) {
	jpeg := base64.StdEncoding.EncodeToString([]byte("\xff\xd8\xff\xe0" + "0123456789012345678901234567890123456789012345678901234567890123"))
	png := base64.StdEncoding.EncodeToString([]byte("\x89PNG\r\n\x1a\n0000"))
	if got := imageType(jpeg); got != "image/jpeg" {
		t.Fatalf("jpeg = %q", got)
	}
	if got := imageType(png); got != "image/png" {
		t.Fatalf("png = %q", got)
	}
}
