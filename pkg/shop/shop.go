// Package shop reads the owner's orders and parcels from their Shop account (shop.app) over Shop's MCP server.
// It only ever calls search_orders: the checkout and spending tools are never exposed.
package shop

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

const (
	// clientID is Shop's public client for personal agents (no secret): shop.dev/docs/authentication.
	clientID = "5c733ab2-1903-400a-891e-7ba20c09e2a3"
	resource = "https://mcp.shop.com"
	// scope is order history only; it cannot buy or pay.
	scope       = "openid personal_agent:orders"
	mcpVersion  = "2026-07-28"
	maxBody     = 1 << 20
	deviceGrant = "urn:ietf:params:oauth:grant-type:device_code"
)

var (
	// ErrNotConnected means the owner has to sign in (again).
	ErrNotConnected = errors.New("Shop is not connected")
	// ErrPending means a sign-in link was given but not approved yet.
	ErrPending = errors.New("the Shop sign-in has not been approved yet")
)

// mu guards the token file: the main agent and subagents each have their own client.
var mu sync.Mutex

type state struct {
	Access     string    `json:"access,omitempty"`
	Refresh    string    `json:"refresh,omitempty"`
	DeviceCode string    `json:"device_code,omitempty"`
	DeviceEnds time.Time `json:"device_ends,omitempty"`
}

// Client talks to Shop. Path is where the sign-in is stored (never in config.json, which the settings API returns).
type Client struct {
	Path            string
	AuthURL, MCPURL string
	HTTP            *http.Client
}

func New(dataDir string) *Client {
	return &Client{
		Path:    filepath.Join(dataDir, "shop.json"),
		AuthURL: "https://accounts.shop.app/oauth",
		MCPURL:  resource + "/",
		HTTP:    &http.Client{Timeout: 20 * time.Second},
	}
}

func (c *Client) load() (s state) {
	if b, err := os.ReadFile(c.Path); err == nil {
		_ = json.Unmarshal(b, &s)
	}
	return s
}

func (c *Client) save(s state) error {
	b, err := json.Marshal(s)
	if err != nil {
		return err
	}
	tmp := c.Path + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, c.Path)
}

type tokenReply struct {
	Access     string `json:"access_token"`
	Refresh    string `json:"refresh_token"`
	DeviceCode string `json:"device_code"`
	Link       string `json:"verification_uri_complete"`
	ExpiresIn  int    `json:"expires_in"`
	Error      string `json:"error"`
}

func (c *Client) post(ctx context.Context, path string, form url.Values) (tokenReply, error) {
	var r tokenReply
	form.Set("client_id", clientID)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.AuthURL+path, strings.NewReader(form.Encode()))
	if err != nil {
		return r, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	res, err := c.HTTP.Do(req)
	if err != nil {
		return r, fmt.Errorf("could not reach Shop: %w", err)
	}
	defer res.Body.Close()
	// The body holds tokens, so it never goes into an error.
	if err := json.NewDecoder(io.LimitReader(res.Body, maxBody)).Decode(&r); err != nil {
		return r, fmt.Errorf("Shop sign-in answered %d", res.StatusCode)
	}
	if res.StatusCode >= 500 {
		return r, fmt.Errorf("Shop sign-in answered %d", res.StatusCode)
	}
	return r, nil
}

// StartLogin returns the link the owner opens to approve access.
func (c *Client) StartLogin(ctx context.Context) (string, error) {
	mu.Lock()
	defer mu.Unlock()
	r, err := c.post(ctx, "/device", url.Values{"resource": {resource}, "scope": {scope}, "device_name": {"PixDroid"}})
	if err != nil {
		return "", err
	}
	if r.DeviceCode == "" || r.Link == "" {
		return "", fmt.Errorf("Shop refused the sign-in (%s)", r.Error)
	}
	s := c.load()
	s.DeviceCode, s.DeviceEnds = r.DeviceCode, time.Now().Add(time.Duration(r.ExpiresIn)*time.Second)
	return r.Link, c.save(s)
}

// token returns an access token, finishing a pending sign-in or (when renew is set) using the refresh token.
func (c *Client) token(ctx context.Context, renew bool) (string, error) {
	mu.Lock()
	defer mu.Unlock()
	s := c.load()
	if s.DeviceCode != "" && time.Now().Before(s.DeviceEnds) {
		r, err := c.post(ctx, "/token", url.Values{"grant_type": {deviceGrant}, "device_code": {s.DeviceCode}})
		if err != nil {
			return "", err
		}
		switch {
		case r.Access != "":
			s = state{Access: r.Access, Refresh: r.Refresh}
			return s.Access, c.save(s)
		case r.Error == "authorization_pending" || r.Error == "slow_down":
			if s.Access == "" {
				return "", ErrPending
			}
		default:
			s.DeviceCode = ""
			if err := c.save(s); err != nil {
				return "", err
			}
		}
	}
	if renew {
		if s.Refresh != "" {
			r, err := c.post(ctx, "/token", url.Values{"grant_type": {"refresh_token"}, "refresh_token": {s.Refresh}})
			if err != nil {
				return "", err // Shop is unreachable: keep the sign-in
			}
			if r.Access != "" {
				s.Access = r.Access
				if r.Refresh != "" {
					s.Refresh = r.Refresh
				}
				return s.Access, c.save(s)
			}
		}
		_ = os.Remove(c.Path)
		return "", ErrNotConnected
	}
	if s.Access == "" {
		return "", ErrNotConnected
	}
	return s.Access, nil
}

// Orders returns Shop's answer (JSON text) for the orders and parcels in progress, or the whole history.
func (c *Client) Orders(ctx context.Context, query string, history bool) (string, error) {
	status := "in_progress"
	if history {
		status = "all"
	}
	orders := map[string]any{"filters": map[string]any{"status": status}, "pagination": map[string]any{"limit": 10}}
	if query != "" {
		orders["query"] = query
	}
	tok, err := c.token(ctx, false)
	if err != nil {
		return "", err
	}
	out, code, err := c.call(ctx, tok, map[string]any{"orders": orders})
	if code == http.StatusUnauthorized {
		if tok, err = c.token(ctx, true); err != nil {
			return "", err
		}
		out, _, err = c.call(ctx, tok, map[string]any{"orders": orders})
	}
	return out, err
}

func (c *Client) call(ctx context.Context, token string, args map[string]any) (string, int, error) {
	const tool = "search_orders"
	body, err := json.Marshal(map[string]any{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": map[string]any{
		"name": tool, "arguments": args,
		"_meta": map[string]any{
			"io.modelcontextprotocol/protocolVersion":    mcpVersion,
			"io.modelcontextprotocol/clientInfo":         map[string]any{"name": "pixdroid", "version": "1"},
			"io.modelcontextprotocol/clientCapabilities": map[string]any{},
		},
	}})
	if err != nil {
		return "", 0, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.MCPURL, bytes.NewReader(body))
	if err != nil {
		return "", 0, err
	}
	for k, v := range map[string]string{
		"Content-Type": "application/json", "Accept": "application/json, text/event-stream",
		"MCP-Protocol-Version": mcpVersion, "Mcp-Method": "tools/call", "Mcp-Name": tool,
		"Authorization": "Bearer " + token,
	} {
		req.Header.Set(k, v)
	}
	res, err := c.HTTP.Do(req)
	if err != nil {
		return "", 0, fmt.Errorf("could not reach Shop: %w", err)
	}
	defer res.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(res.Body, maxBody))
	if err != nil {
		return "", res.StatusCode, err
	}
	if res.StatusCode != http.StatusOK {
		return "", res.StatusCode, fmt.Errorf("Shop answered %d", res.StatusCode)
	}
	// The reply is plain JSON, or one server-sent event whose data line is the JSON.
	if i := bytes.Index(raw, []byte("data:")); i >= 0 && !bytes.HasPrefix(bytes.TrimSpace(raw), []byte("{")) {
		raw, _, _ = bytes.Cut(raw[i+len("data:"):], []byte("\n"))
	}
	var reply struct {
		Result *struct {
			Content []struct {
				Text string `json:"text"`
			} `json:"content"`
			Structured json.RawMessage `json:"structuredContent"`
			IsError    bool            `json:"isError"`
		} `json:"result"`
		Error *struct {
			Message string `json:"message"`
		} `json:"error"`
	}
	if err := json.Unmarshal(raw, &reply); err != nil {
		return "", res.StatusCode, errors.New("Shop sent an unreadable answer")
	}
	if reply.Error != nil {
		return "", res.StatusCode, fmt.Errorf("Shop: %s", reply.Error.Message)
	}
	if reply.Result == nil {
		return "", res.StatusCode, errors.New("Shop sent an empty answer")
	}
	out := string(reply.Result.Structured)
	if out == "" {
		for _, p := range reply.Result.Content {
			out += p.Text
		}
	}
	if reply.Result.IsError {
		return "", res.StatusCode, fmt.Errorf("Shop: %.300s", out)
	}
	return out, res.StatusCode, nil
}
