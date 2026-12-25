package mail

import (
	"encoding/base64"
	"errors"
	"net/smtp"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/google"
)

var errLogin = errors.New("the mail server refused the login")

// withSecret runs f with the account ready to log in. For a Google account the password field carries
// a one-hour token, and a refused one is swapped for a new one once.
func withSecret(acct config.EmailConfig, f func(config.EmailConfig) error) error {
	if !acct.Google || !acct.Configured() {
		return f(acct)
	}
	token, err := google.Token(google.Gmail, "")
	if err != nil {
		return err
	}
	acct.Password = token
	if err = f(acct); !errors.Is(err, errLogin) {
		return err
	}
	if acct.Password, err = google.Token(google.Gmail, token); err != nil {
		return err
	}
	return f(acct)
}

func xoauthString(user, token string) string {
	return "user=" + user + "\x01auth=Bearer " + token + "\x01\x01"
}

func xoauthB64(user, token string) string {
	return base64.StdEncoding.EncodeToString([]byte(xoauthString(user, token)))
}

// xoauth is SMTP's side of Google's XOAUTH2 login.
type xoauth struct{ user, token string }

func (a xoauth) Start(s *smtp.ServerInfo) (string, []byte, error) {
	if !s.TLS {
		return "", nil, errors.New("unencrypted connection")
	}
	return "XOAUTH2", []byte(xoauthString(a.user, a.token)), nil
}

// Next answers the server's error details with an empty line, which makes it send the final refusal.
func (a xoauth) Next(_ []byte, more bool) ([]byte, error) {
	if more {
		return []byte{}, nil
	}
	return nil, nil
}
