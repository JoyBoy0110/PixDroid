// Package mail sends plain-text email over SMTP for the send_email tool.
package mail

import (
	"crypto/tls"
	"encoding/base64"
	"errors"
	"fmt"
	"mime"
	"net"
	"net/mail"
	"net/smtp"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// Message is one email to send.
type Message struct {
	To      []string
	Cc      []string
	Subject string
	Body    string
}

// ParseAddresses splits "a@x.com, b@y.com" and checks every address.
func ParseAddresses(s string) ([]string, error) {
	var out []string
	for _, part := range strings.FieldsFunc(s, func(r rune) bool { return r == ',' || r == ';' }) {
		part = strings.TrimSpace(part)
		if part == "" {
			continue
		}
		a, err := mail.ParseAddress(part)
		if err != nil {
			return nil, fmt.Errorf("invalid email address %q", part)
		}
		out = append(out, a.Address)
	}
	if len(out) == 0 {
		return nil, errors.New("no recipient")
	}
	return out, nil
}

// build renders the message with UTF-8 safe headers and a base64 body.
func build(from string, m Message, now time.Time) []byte {
	var b strings.Builder
	b.WriteString("From: " + from + "\r\n")
	b.WriteString("To: " + strings.Join(m.To, ", ") + "\r\n")
	if len(m.Cc) > 0 {
		b.WriteString("Cc: " + strings.Join(m.Cc, ", ") + "\r\n")
	}
	b.WriteString("Subject: " + mime.QEncoding.Encode("utf-8", oneLine(m.Subject)) + "\r\n")
	b.WriteString("Date: " + now.Format(time.RFC1123Z) + "\r\n")
	b.WriteString("MIME-Version: 1.0\r\n")
	b.WriteString("Content-Type: text/plain; charset=UTF-8\r\n")
	b.WriteString("Content-Transfer-Encoding: base64\r\n\r\n")
	enc := base64.StdEncoding.EncodeToString([]byte(m.Body))
	for len(enc) > 76 {
		b.WriteString(enc[:76] + "\r\n")
		enc = enc[76:]
	}
	b.WriteString(enc + "\r\n")
	return []byte(b.String())
}

// oneLine keeps header injection out: no line breaks in a header value.
func oneLine(s string) string {
	return strings.Join(strings.Fields(strings.NewReplacer("\r", " ", "\n", " ").Replace(s)), " ")
}

// Send delivers m through the configured account: implicit TLS on port 465, STARTTLS otherwise.
func Send(cfg config.EmailConfig, m Message) error {
	return withSecret(cfg, func(c config.EmailConfig) error { return send(c, m, false) })
}

// send is Send; plain skips TLS and login (for tests against a local fake server).
func send(cfg config.EmailConfig, m Message, plain bool) error {
	if !cfg.Configured() && !plain {
		return errors.New("email is not set up: add your mail account in Preferences → Email")
	}
	port := cfg.Port
	if port == 0 {
		port = 587
	}
	from := cfg.From
	if from == "" {
		from = cfg.Username
	}
	if _, err := mail.ParseAddress(from); err != nil {
		return fmt.Errorf("invalid sender address %q", from)
	}
	addr := net.JoinHostPort(cfg.Host, fmt.Sprint(port))
	d := net.Dialer{Timeout: 15 * time.Second}

	var conn net.Conn
	var err error
	if port == 465 && !plain {
		conn, err = tls.DialWithDialer(&d, "tcp", addr, &tls.Config{ServerName: cfg.Host, MinVersion: tls.VersionTLS12})
	} else {
		conn, err = d.Dial("tcp", addr)
	}
	if err != nil {
		return fmt.Errorf("cannot reach the mail server %s: %w", addr, err)
	}
	_ = conn.SetDeadline(time.Now().Add(45 * time.Second))
	c, err := smtp.NewClient(conn, cfg.Host)
	if err != nil {
		_ = conn.Close()
		return fmt.Errorf("mail server did not answer: %w", err)
	}
	defer func() { _ = c.Close() }()

	if !plain {
		if port != 465 {
			if ok, _ := c.Extension("STARTTLS"); !ok {
				return errors.New("the mail server does not offer a secure connection (STARTTLS)")
			}
			if err := c.StartTLS(&tls.Config{ServerName: cfg.Host, MinVersion: tls.VersionTLS12}); err != nil {
				return fmt.Errorf("secure connection failed: %w", err)
			}
		}
		auth := smtp.PlainAuth("", cfg.Username, cfg.Password, cfg.Host)
		if cfg.Google {
			auth = xoauth{cfg.Username, cfg.Password}
		}
		if err := c.Auth(auth); err != nil {
			return fmt.Errorf("%w (for Gmail: connect Google, or use an app password): %w", errLogin, err)
		}
	}
	if err := c.Mail(from); err != nil {
		return fmt.Errorf("sender rejected: %w", err)
	}
	for _, r := range append(append([]string{}, m.To...), m.Cc...) {
		if err := c.Rcpt(r); err != nil {
			return fmt.Errorf("recipient %s rejected: %w", r, err)
		}
	}
	w, err := c.Data()
	if err != nil {
		return err
	}
	if _, err := w.Write(build(from, m, time.Now())); err != nil {
		return err
	}
	if err := w.Close(); err != nil {
		return err
	}
	return c.Quit()
}
