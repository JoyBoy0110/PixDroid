package mail

import (
	"crypto/tls"
	"encoding/base64"
	"errors"
	"fmt"
	"html"
	"io"
	"mime"
	"mime/multipart"
	"mime/quotedprintable"
	"net"
	"net/mail"
	"strconv"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// Attachment is a file that came with an email.
type Attachment struct {
	Name string
	Type string
	Data []byte
}

// Full is one whole email: its text and its attachments.
type Full struct {
	Summary
	Text        string
	Attachments []Attachment
}

const (
	maxMessage = 25 << 20 // the whole message, attachments included
	maxText    = 40000
)

// Get reads one whole email (by the UID that Recent gave) over IMAP, read-only.
func Get(acct config.EmailConfig, uid int) (*Full, error) {
	if !acct.Configured() {
		return nil, errors.New("no mail account is set up")
	}
	var out *Full
	err := withSecret(acct, func(a config.EmailConfig) error {
		d := &net.Dialer{Timeout: 15 * time.Second}
		conn, err := tls.DialWithDialer(d, "tcp", net.JoinHostPort(IMAPHost(a.Host), "993"), &tls.Config{MinVersion: tls.VersionTLS12})
		if err != nil {
			return fmt.Errorf("could not reach the mail server: %w", err)
		}
		defer conn.Close()
		_ = conn.SetDeadline(time.Now().Add(90 * time.Second))
		out, err = getOver(conn, a, uid)
		return err
	})
	return out, err
}

func getOver(conn io.ReadWriter, acct config.EmailConfig, uid int) (*Full, error) {
	c, err := openInbox(conn, acct, maxMessage)
	if err != nil {
		return nil, err
	}
	resp, err := c.run("UID FETCH " + strconv.Itoa(uid) + " (FLAGS BODY.PEEK[])")
	if err != nil {
		return nil, err
	}
	_, _ = c.run("LOGOUT")
	joined := strings.Join(resp, "\n")
	first, last := strings.Index(joined, "\x00"), strings.LastIndex(joined, "\x00")
	if first < 0 || last <= first {
		return nil, errors.New("that email was not found (the number comes from the list; ask for the list again)")
	}
	return ParseFull(joined[first+1:last], !strings.Contains(joined[:first], `\Seen`), uid)
}

// ParseFull reads a raw RFC 822 message into text and attachments.
func ParseFull(raw string, unread bool, uid int) (*Full, error) {
	msg, err := mail.ReadMessage(strings.NewReader(raw))
	if err != nil {
		return nil, err
	}
	dec := new(mime.WordDecoder)
	decode := func(s string) string {
		if d, err := dec.DecodeHeader(s); err == nil {
			return d
		}
		return s
	}
	f := &Full{Summary: Summary{UID: uid, From: decode(msg.Header.Get("From")), Subject: decode(msg.Header.Get("Subject")), Unread: unread}}
	if t, err := msg.Header.Date(); err == nil {
		f.Date = t
	}
	var plain, htmlText string
	walk(msg.Header.Get("Content-Type"), msg.Header.Get("Content-Transfer-Encoding"), msg.Header.Get("Content-Disposition"), msg.Body, f, &plain, &htmlText)
	text := plain
	if strings.TrimSpace(text) == "" {
		text = htmlText
	}
	if r := []rune(strings.TrimSpace(text)); len(r) > maxText {
		text = string(r[:maxText]) + "\n[…cut]"
	}
	f.Text = strings.TrimSpace(text)
	f.Snippet = snippet(f.Text, 400)
	return f, nil
}

func decodeBody(encoding string, body io.Reader) []byte {
	var r io.Reader = body
	switch strings.ToLower(strings.TrimSpace(encoding)) {
	case "quoted-printable":
		r = quotedprintable.NewReader(body)
	case "base64":
		r = base64.NewDecoder(base64.StdEncoding, &stripNewlines{body})
	}
	b, _ := io.ReadAll(io.LimitReader(r, maxMessage))
	return b
}

func walk(contentType, encoding, disposition string, body io.Reader, f *Full, plain, htmlText *string) {
	mt, params, err := mime.ParseMediaType(contentType)
	if err != nil {
		mt = "text/plain"
	}
	if strings.HasPrefix(mt, "multipart/") {
		mr := multipart.NewReader(body, params["boundary"])
		for {
			p, err := mr.NextPart()
			if err != nil {
				return
			}
			walk(p.Header.Get("Content-Type"), p.Header.Get("Content-Transfer-Encoding"), p.Header.Get("Content-Disposition"), p, f, plain, htmlText)
		}
	}
	dispo, dparams, _ := mime.ParseMediaType(disposition)
	name := dparams["filename"]
	if name == "" {
		name = params["name"]
	}
	if d, err := new(mime.WordDecoder).DecodeHeader(name); err == nil {
		name = d
	}
	data := decodeBody(encoding, body)
	if name != "" || dispo == "attachment" || (!strings.HasPrefix(mt, "text/") && mt != "message/rfc822") {
		if name == "" {
			name = "file"
		}
		if len(data) > 0 {
			f.Attachments = append(f.Attachments, Attachment{Name: name, Type: mt, Data: data})
		}
		return
	}
	text := string(data)
	switch mt {
	case "text/html":
		if *htmlText == "" {
			*htmlText = strings.TrimSpace(html2text(text))
		}
	default:
		if *plain == "" {
			*plain = text
		}
	}
}

func html2text(s string) string {
	return strings.TrimSpace(reSpace.ReplaceAllString(html.UnescapeString(reTags.ReplaceAllString(s, " ")), " "))
}
