// Package google talks to Google with short-lived tokens that the Android app hands out.
package google

import (
	"bufio"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"time"
)

// Services the app can give a token for.
const (
	Gmail      = "gmail"
	DriveRead  = "drive_read"
	DriveWrite = "drive_write"
)

// SocketAddr is the app's local socket ("@" is Linux's abstract namespace). Tests point it elsewhere.
var SocketAddr = "@pixdroid-google"

// Token asks the app for an access token. Pass the token Google just refused so the app drops it.
// The lasting grant stays with Play services; nothing is written to disk here.
func Token(service, refused string) (string, error) {
	var conn net.Conn
	var err error
	// The backend can start a moment before the app has opened its socket.
	for i := 0; ; i++ {
		if conn, err = net.DialTimeout("unix", SocketAddr, 5*time.Second); err == nil || i == 9 {
			break
		}
		time.Sleep(time.Second)
	}
	if err != nil {
		return "", fmt.Errorf("Google sign-in needs the PixDroid app on this phone: %w", err)
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(30 * time.Second))
	if err := json.NewEncoder(conn).Encode(map[string]string{"service": service, "refused": refused}); err != nil {
		return "", err
	}
	var out struct {
		Token string `json:"token"`
		Error string `json:"error"`
	}
	if err := json.NewDecoder(bufio.NewReader(conn)).Decode(&out); err != nil {
		return "", fmt.Errorf("Google sign-in gave no answer: %w", err)
	}
	if out.Token == "" {
		if out.Error == "" {
			out.Error = "no token"
		}
		return "", errors.New("Google sign-in: " + out.Error)
	}
	return out.Token, nil
}
