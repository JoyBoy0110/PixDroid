// Package docread turns a file (PDF, Word, text, calendar invite, web page) into text the assistant can understand.
package docread

import (
	"archive/zip"
	"bytes"
	"errors"
	"html"
	"io"
	"path/filepath"
	"regexp"
	"strings"

	"github.com/dslipak/pdf"
)

// MaxChars is how much text of one file is handed to the model.
const MaxChars = 30000

// IsImage reports whether the file is a picture (to be shown to a vision model rather than read as text).
func IsImage(name, mime string) bool {
	mime = strings.ToLower(mime)
	if strings.HasPrefix(mime, "image/") {
		return true
	}
	switch strings.ToLower(filepath.Ext(name)) {
	case ".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic":
		return true
	}
	return false
}

var (
	reTags    = regexp.MustCompile(`(?s)<(script|style)[^>]*>.*?</(script|style)>|<[^>]+>`)
	reParaEnd = regexp.MustCompile(`</w:p>|<w:br/>|<w:tab/>`)
	reBlank   = regexp.MustCompile(`\n{3,}`)
)

// Text extracts the readable text of a document. Pictures are not handled here (see IsImage).
func Text(name, mime string, data []byte) (string, error) {
	ext := strings.ToLower(filepath.Ext(name))
	mime = strings.ToLower(mime)
	var out string
	var err error
	switch {
	case ext == ".pdf" || mime == "application/pdf":
		out, err = pdfText(data)
	case ext == ".docx" || strings.Contains(mime, "wordprocessingml"):
		out, err = docxText(data)
	case ext == ".html" || ext == ".htm" || mime == "text/html":
		out = html.UnescapeString(reTags.ReplaceAllString(string(data), " "))
	case ext == ".ics" || ext == ".vcs" || mime == "text/calendar":
		out = unfoldICS(string(data))
	case strings.HasPrefix(mime, "text/") || isTextExt(ext) || looksLikeText(data):
		out = string(data)
	default:
		return "", errors.New("this file type can't be read as text")
	}
	if err != nil {
		return "", err
	}
	out = strings.TrimSpace(reBlank.ReplaceAllString(strings.ReplaceAll(out, "\r", ""), "\n\n"))
	if r := []rune(out); len(r) > MaxChars {
		out = string(r[:MaxChars]) + "\n[…cut]"
	}
	if out == "" {
		return "", errors.New("no readable text in this file (a scanned PDF needs to be shared as a picture)")
	}
	return out, nil
}

func isTextExt(ext string) bool {
	switch ext {
	case ".txt", ".csv", ".md", ".json", ".xml", ".log", ".eml", ".tsv":
		return true
	}
	return false
}

func looksLikeText(b []byte) bool {
	if len(b) > 4096 {
		b = b[:4096]
	}
	return len(b) > 0 && !bytes.Contains(b, []byte{0})
}

func pdfText(data []byte) (string, error) {
	r, err := pdf.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		return "", err
	}
	pr, err := r.GetPlainText()
	if err != nil {
		return "", err
	}
	b, err := io.ReadAll(io.LimitReader(pr, 400000))
	return string(b), err
}

func docxText(data []byte) (string, error) {
	zr, err := zip.NewReader(bytes.NewReader(data), int64(len(data)))
	if err != nil {
		return "", err
	}
	for _, f := range zr.File {
		if f.Name != "word/document.xml" {
			continue
		}
		rc, err := f.Open()
		if err != nil {
			return "", err
		}
		defer rc.Close()
		b, err := io.ReadAll(io.LimitReader(rc, 8<<20))
		if err != nil {
			return "", err
		}
		x := reParaEnd.ReplaceAllString(string(b), "\n")
		return html.UnescapeString(reTags.ReplaceAllString(x, "")), nil
	}
	return "", errors.New("not a Word document")
}

// unfoldICS joins folded lines of an iCalendar file so each property is on one line.
func unfoldICS(s string) string {
	s = strings.ReplaceAll(s, "\r\n", "\n")
	return strings.NewReplacer("\n ", "", "\n\t", "").Replace(s)
}
