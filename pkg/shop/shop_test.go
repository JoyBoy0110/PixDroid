package shop

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"testing"
)

func TestSignInOrdersRefreshAndSignOut(t *testing.T) {
	approved, refreshWorks, valid := false, true, "a1"
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/device":
			fmt.Fprint(w, `{"device_code":"d","verification_uri_complete":"https://x/approve","expires_in":900}`)
		case "/token":
			switch {
			case r.FormValue("grant_type") == "refresh_token" && refreshWorks:
				valid = "a2"
				fmt.Fprint(w, `{"access_token":"a2"}`)
			case r.FormValue("grant_type") == deviceGrant && approved:
				fmt.Fprint(w, `{"access_token":"a1","refresh_token":"r1"}`)
			default:
				w.WriteHeader(400)
				fmt.Fprint(w, `{"error":"authorization_pending"}`)
			}
		default:
			if r.Header.Get("Mcp-Name") != "search_orders" || r.Header.Get("MCP-Protocol-Version") != mcpVersion {
				w.WriteHeader(400)
				return
			}
			if r.Header.Get("Authorization") != "Bearer "+valid {
				w.WriteHeader(401)
				return
			}
			fmt.Fprint(w, "event: message\ndata: {\"result\":{\"structuredContent\":{\"orders\":[]}}}\n\n")
		}
	}))
	defer srv.Close()
	c := New(t.TempDir())
	c.AuthURL, c.MCPURL = srv.URL, srv.URL+"/mcp"
	ctx := context.Background()

	if _, err := c.Orders(ctx, "", false); !errors.Is(err, ErrNotConnected) {
		t.Fatalf("before sign-in: %v", err)
	}
	if link, err := c.StartLogin(ctx); err != nil || link != "https://x/approve" {
		t.Fatal(link, err)
	}
	if _, err := c.Orders(ctx, "", false); !errors.Is(err, ErrPending) {
		t.Fatalf("pending: %v", err)
	}
	approved = true
	if out, err := c.Orders(ctx, "", false); err != nil || out != `{"orders":[]}` {
		t.Fatal(out, err)
	}
	if info, err := os.Stat(c.Path); err != nil || info.Mode().Perm() != 0o600 {
		t.Fatal("token file must be private", info, err)
	}
	valid = "expired"
	if _, err := c.Orders(ctx, "", false); err != nil {
		t.Fatalf("refresh: %v", err)
	}
	valid, refreshWorks = "expired", false
	if _, err := c.Orders(ctx, "", false); !errors.Is(err, ErrNotConnected) {
		t.Fatalf("revoked: %v", err)
	}
	if _, err := os.Stat(c.Path); !os.IsNotExist(err) {
		t.Fatal("a dead sign-in must be removed")
	}
}
