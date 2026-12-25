package google

import (
	"bufio"
	"context"
	"encoding/json"
	"net"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
)

// fakeApp stands in for the Android app: a fresh token, or a second one after a refusal.
func fakeApp(t *testing.T) {
	old := SocketAddr
	SocketAddr = filepath.Join(t.TempDir(), "s")
	l, err := net.Listen("unix", SocketAddr)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { l.Close(); SocketAddr = old })
	go func() {
		for {
			c, err := l.Accept()
			if err != nil {
				return
			}
			var in map[string]string
			_ = json.NewDecoder(bufio.NewReader(c)).Decode(&in)
			tok := "one"
			if in["refused"] != "" {
				tok = "two"
			}
			_ = json.NewEncoder(c).Encode(map[string]string{"token": tok})
			c.Close()
		}
	}()
}

func TestDriveRefreshesRefusedTokenAndExportsDocs(t *testing.T) {
	fakeApp(t)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Authorization") != "Bearer two" {
			w.WriteHeader(http.StatusUnauthorized)
			return
		}
		switch {
		case strings.HasSuffix(r.URL.Path, "/export"):
			_, _ = w.Write([]byte("doc text " + r.URL.Query().Get("mimeType")))
		case strings.HasSuffix(r.URL.Path, "/files/abc"):
			_, _ = w.Write([]byte(`{"id":"abc","name":"Plan","mimeType":"application/vnd.google-apps.document"}`))
		case r.Method == "POST":
			_, _ = w.Write([]byte(`{"id":"new","name":"n.txt"}`))
		default:
			_, _ = w.Write([]byte(`{"files":[{"id":"abc","name":"Plan"}]}`))
		}
	}))
	defer srv.Close()
	old := apiBase
	apiBase = srv.URL
	defer func() { apiBase = old }()

	ctx := context.Background()
	files, err := Search(ctx, "it's", 5)
	if err != nil || len(files) != 1 {
		t.Fatal(files, err)
	}
	_, data, err := Download(ctx, "abc")
	if err != nil || string(data) != "doc text text/plain" {
		t.Fatal(string(data), err)
	}
	if f, err := Create(ctx, "n.txt", "hi"); err != nil || f.ID != "new" {
		t.Fatal(f, err)
	}
}
