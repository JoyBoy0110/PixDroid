package google

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"mime/multipart"
	"net/http"
	"net/textproto"
	"net/url"
	"strings"
	"time"
)

// apiBase is a variable for tests.
var apiBase = "https://www.googleapis.com"

var client = &http.Client{Timeout: 60 * time.Second}

const maxDownload = 25 << 20

// File is one Drive file.
type File struct {
	ID       string `json:"id"`
	Name     string `json:"name"`
	MimeType string `json:"mimeType"`
	Modified string `json:"modifiedTime"`
}

// call sends one request with a fresh token, and once more if Google refuses it.
func call(ctx context.Context, service, method, url, contentType string, body []byte) ([]byte, error) {
	token, err := Token(service, "")
	if err != nil {
		return nil, err
	}
	for try := 0; ; try++ {
		req, err := http.NewRequestWithContext(ctx, method, url, bytes.NewReader(body))
		if err != nil {
			return nil, err
		}
		req.Header.Set("Authorization", "Bearer "+token)
		if contentType != "" {
			req.Header.Set("Content-Type", contentType)
		}
		resp, err := client.Do(req)
		if err != nil {
			return nil, err
		}
		data, err := io.ReadAll(io.LimitReader(resp.Body, maxDownload+1))
		resp.Body.Close()
		if err != nil {
			return nil, err
		}
		if resp.StatusCode == http.StatusUnauthorized && try == 0 {
			if token, err = Token(service, token); err != nil {
				return nil, err
			}
			continue
		}
		if resp.StatusCode/100 != 2 {
			return nil, fmt.Errorf("Google Drive answered %d: %.300s", resp.StatusCode, data)
		}
		if len(data) > maxDownload {
			return nil, fmt.Errorf("the file is larger than 25 MB")
		}
		return data, nil
	}
}

// Search finds files whose name or content has query; an empty query lists the latest ones.
func Search(ctx context.Context, query string, limit int) ([]File, error) {
	q := url.Values{"fields": {"files(id,name,mimeType,modifiedTime)"}, "pageSize": {fmt.Sprint(limit)}}
	if query == "" {
		q.Set("q", "trashed=false")
		q.Set("orderBy", "modifiedTime desc")
	} else {
		// Drive refuses orderBy together with a full-text search.
		v := "'" + strings.NewReplacer(`\`, `\\`, `'`, `\'`).Replace(query) + "'"
		q.Set("q", "(name contains "+v+" or fullText contains "+v+") and trashed=false")
	}
	data, err := call(ctx, DriveRead, "GET", apiBase+"/drive/v3/files?"+q.Encode(), "", nil)
	if err != nil {
		return nil, err
	}
	var out struct {
		Files []File `json:"files"`
	}
	return out.Files, json.Unmarshal(data, &out)
}

// Download returns a file's bytes. Google Docs, Sheets and Slides are exported as text.
func Download(ctx context.Context, id string) (File, []byte, error) {
	base := apiBase + "/drive/v3/files/" + url.PathEscape(id)
	var f File
	meta, err := call(ctx, DriveRead, "GET", base+"?fields=id,name,mimeType", "", nil)
	if err == nil {
		err = json.Unmarshal(meta, &f)
	}
	if err != nil {
		return f, nil, err
	}
	src := base + "?alt=media"
	if strings.HasPrefix(f.MimeType, "application/vnd.google-apps.") {
		f.MimeType = "text/plain"
		if bytes.Contains(meta, []byte("apps.spreadsheet")) {
			f.MimeType = "text/csv"
		}
		src = base + "/export?mimeType=" + url.QueryEscape(f.MimeType)
	}
	data, err := call(ctx, DriveRead, "GET", src, "", nil)
	return f, data, err
}

// Create saves a new text file to the top of the user's Drive.
func Create(ctx context.Context, name, content string) (File, error) {
	var body bytes.Buffer
	w := multipart.NewWriter(&body)
	meta, _ := json.Marshal(map[string]string{"name": name})
	for _, p := range []struct {
		typ  string
		data []byte
	}{{"application/json; charset=UTF-8", meta}, {"text/plain; charset=UTF-8", []byte(content)}} {
		part, err := w.CreatePart(textproto.MIMEHeader{"Content-Type": {p.typ}})
		if err != nil {
			return File{}, err
		}
		_, _ = part.Write(p.data)
	}
	if err := w.Close(); err != nil {
		return File{}, err
	}
	data, err := call(ctx, DriveWrite, "POST", apiBase+"/upload/drive/v3/files?uploadType=multipart&fields=id,name",
		"multipart/related; boundary="+w.Boundary(), body.Bytes())
	var f File
	if err == nil {
		err = json.Unmarshal(data, &f)
	}
	return f, err
}
