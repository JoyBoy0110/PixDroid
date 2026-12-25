package mail

import (
	"bufio"
	"encoding/json"
	"errors"
	"net"
	"path/filepath"
	"strings"
	"testing"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/google"
)

func TestGoogleLoginRetriesRefusedToken(t *testing.T) {
	old := google.SocketAddr
	google.SocketAddr = filepath.Join(t.TempDir(), "s")
	l, err := net.Listen("unix", google.SocketAddr)
	if err != nil {
		t.Fatal(err)
	}
	defer func() { l.Close(); google.SocketAddr = old }()
	go func() {
		for {
			c, err := l.Accept()
			if err != nil {
				return
			}
			var in map[string]string
			_ = json.NewDecoder(c).Decode(&in)
			tok := "stale"
			if in["refused"] == "stale" {
				tok = "good"
			}
			_ = json.NewEncoder(c).Encode(map[string]string{"token": tok})
			c.Close()
		}
	}()

	// A server that refuses every token but "good", the way Gmail does: "+ details", empty line, NO.
	login := func(a config.EmailConfig) error {
		client, server := net.Pipe()
		defer client.Close()
		go func() {
			defer server.Close()
			r := bufio.NewReader(server)
			_, _ = server.Write([]byte("* OK ready\r\n"))
			for {
				line, err := r.ReadString('\n')
				if err != nil {
					return
				}
				tag, cmd, _ := strings.Cut(strings.TrimSpace(line), " ")
				if strings.HasPrefix(cmd, "AUTHENTICATE") && !strings.HasSuffix(cmd, xoauthB64("me@x.com", "good")) {
					_, _ = server.Write([]byte("+ eyJ9\r\n"))
					if _, err := r.ReadString('\n'); err != nil {
						return
					}
					_, _ = server.Write([]byte(tag + " NO refused\r\n"))
					continue
				}
				_, _ = server.Write([]byte(tag + " OK\r\n"))
			}
		}()
		_, err := openInbox(client, a, 1<<10)
		return err
	}
	acct := config.EmailConfig{Host: "smtp.gmail.com", Username: "me@x.com", Google: true}
	if !acct.Configured() {
		t.Fatal("a Google account needs no password")
	}
	if err := withSecret(acct, login); err != nil {
		t.Fatal(err)
	}
	refuse := func(a config.EmailConfig) error { return errLogin }
	if err := withSecret(acct, refuse); !errors.Is(err, errLogin) {
		t.Fatal(err)
	}
}
