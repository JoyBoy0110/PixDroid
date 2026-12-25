package mail

import (
	"bufio"
	"crypto/tls"
	"errors"
	"fmt"
	"html"
	"io"
	"mime"
	"mime/multipart"
	"mime/quotedprintable"
	"net"
	"net/mail"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"

	"encoding/base64"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// Summary is one received email, trimmed for the assistant.
type Summary struct {
	UID     int
	From    string
	Subject string
	Date    time.Time
	Unread  bool
	Snippet string
}

// ReadOptions says which mail to list. Zero values mean: last 3 days, up to 15, read and unread.
type ReadOptions struct {
	Days       int
	Limit      int
	UnreadOnly bool
}

// IMAPHost guesses the incoming server from the SMTP host the person saved (smtp.gmail.com → imap.gmail.com).
func IMAPHost(smtpHost string) string {
	h := strings.ToLower(strings.TrimSpace(smtpHost))
	switch {
	case strings.Contains(h, "outlook") || strings.Contains(h, "office365") || strings.Contains(h, "hotmail"):
		return "outlook.office365.com"
	case strings.HasPrefix(h, "imap."):
		return h
	case strings.HasPrefix(h, "smtp-mail."):
		return "imap-mail." + strings.TrimPrefix(h, "smtp-mail.")
	case strings.HasPrefix(h, "smtp."):
		return "imap." + strings.TrimPrefix(h, "smtp.")
	}
	return h
}

// Recent reads the newest messages of the inbox over IMAP (read-only: nothing is marked as read or changed).
func Recent(acct config.EmailConfig, opts ReadOptions) ([]Summary, error) {
	if !acct.Configured() {
		return nil, errors.New("no mail account is set up")
	}
	var out []Summary
	err := withSecret(acct, func(a config.EmailConfig) error {
		d := &net.Dialer{Timeout: 15 * time.Second}
		conn, err := tls.DialWithDialer(d, "tcp", net.JoinHostPort(IMAPHost(a.Host), "993"), &tls.Config{MinVersion: tls.VersionTLS12})
		if err != nil {
			return fmt.Errorf("could not reach the mail server: %w", err)
		}
		defer conn.Close()
		_ = conn.SetDeadline(time.Now().Add(45 * time.Second))
		out, err = recentOver(conn, a, opts, time.Now())
		return err
	})
	return out, err
}

type imapConn struct {
	r      *bufio.Reader
	w      io.Writer
	seq    int
	maxLit int // largest literal accepted, in bytes
}

// run sends one command and returns every untagged line (literals joined in) up to the tagged answer.
func (c *imapConn) run(cmd string) ([]string, error) {
	c.seq++
	tag := fmt.Sprintf("a%d", c.seq)
	if _, err := fmt.Fprintf(c.w, "%s %s\r\n", tag, cmd); err != nil {
		return nil, err
	}
	var out []string
	for {
		line, err := c.r.ReadString('\n')
		if err != nil {
			return out, err
		}
		line = strings.TrimRight(line, "\r\n")
		// We send no literals, so "+" is a refused XOAUTH2 login waiting for an empty line.
		if line == "+" || strings.HasPrefix(line, "+ ") {
			if _, err := io.WriteString(c.w, "\r\n"); err != nil {
				return out, err
			}
			continue
		}
		// A literal "{n}" at the end means n raw bytes follow, then the rest of the line.
		for {
			i := strings.LastIndex(line, "{")
			if i < 0 || !strings.HasSuffix(line, "}") {
				break
			}
			n, err := strconv.Atoi(line[i+1 : len(line)-1])
			if err != nil || n < 0 || n > c.maxLit {
				break
			}
			buf := make([]byte, n)
			if _, err := io.ReadFull(c.r, buf); err != nil {
				return out, err
			}
			rest, err := c.r.ReadString('\n')
			if err != nil {
				return out, err
			}
			line = line[:i] + "\x00" + string(buf) + "\x00" + strings.TrimRight(rest, "\r\n")
		}
		if strings.HasPrefix(line, tag+" ") {
			if strings.HasPrefix(line, tag+" OK") {
				return out, nil
			}
			return out, errors.New(strings.TrimSpace(strings.TrimPrefix(line, tag+" ")))
		}
		out = append(out, line)
	}
}

func quoteIMAP(s string) string {
	return `"` + strings.NewReplacer(`\`, `\\`, `"`, `\"`).Replace(s) + `"`
}

var reSearch = regexp.MustCompile(`^\* SEARCH ?(.*)$`)

func recentOver(conn io.ReadWriter, acct config.EmailConfig, opts ReadOptions, now time.Time) ([]Summary, error) {
	if opts.Days <= 0 {
		opts.Days = 3
	}
	if opts.Limit <= 0 || opts.Limit > 30 {
		opts.Limit = 15
	}
	c, err := openInbox(conn, acct, 1<<20)
	if err != nil {
		return nil, err
	}
	crit := "SINCE " + now.AddDate(0, 0, -opts.Days).Format("02-Jan-2006")
	if opts.UnreadOnly {
		crit = "UNSEEN " + crit
	}
	lines, err := c.run("UID SEARCH " + crit)
	if err != nil {
		return nil, err
	}
	var ids []string
	for _, l := range lines {
		if m := reSearch.FindStringSubmatch(l); m != nil {
			ids = append(ids, strings.Fields(m[1])...)
		}
	}
	if len(ids) > opts.Limit {
		ids = ids[len(ids)-opts.Limit:]
	}
	var out []Summary
	if len(ids) > 0 {
		// One request for all of them: a round trip per message was most of the wait.
		resp, err := c.run("UID FETCH " + strings.Join(ids, ",") + " (FLAGS BODY.PEEK[]<0.6000>)")
		if err != nil {
			return nil, err
		}
		for _, line := range resp {
			if s, ok := parseFetch(line); ok {
				out = append(out, s)
			}
		}
		// Newest first; the server answers in its own order.
		slices.SortFunc(out, func(a, b Summary) int { return b.UID - a.UID })
	}
	_, _ = c.run("LOGOUT")
	return out, nil
}

func openInbox(conn io.ReadWriter, acct config.EmailConfig, maxLit int) (*imapConn, error) {
	c := &imapConn{r: bufio.NewReader(conn), w: conn, maxLit: maxLit}
	if _, err := c.r.ReadString('\n'); err != nil { // greeting
		return nil, err
	}
	login := "LOGIN " + quoteIMAP(acct.Username) + " " + quoteIMAP(acct.Password)
	if acct.Google {
		login = "AUTHENTICATE XOAUTH2 " + xoauthB64(acct.Username, acct.Password)
	}
	if _, err := c.run(login); err != nil {
		return nil, fmt.Errorf("%w (for Gmail: connect Google or use an app password, and switch IMAP on): %w", errLogin, err)
	}
	if _, err := c.run("EXAMINE INBOX"); err != nil {
		return nil, err
	}
	return c, nil
}

var reUID = regexp.MustCompile(`UID (\d+)`)

// parseFetch reads the FLAGS and the message literal of one FETCH answer.
func parseFetch(resp string) (Summary, bool) {
	first := strings.Index(resp, "\x00")
	last := strings.LastIndex(resp, "\x00")
	if first < 0 || last <= first {
		return Summary{}, false
	}
	raw := resp[first+1 : last]
	msg, err := mail.ReadMessage(strings.NewReader(raw))
	if err != nil {
		return Summary{}, false
	}
	dec := new(mime.WordDecoder)
	decode := func(s string) string {
		if d, err := dec.DecodeHeader(s); err == nil {
			return d
		}
		return s
	}
	s := Summary{
		UID:     atoiOr(reUID.FindStringSubmatch(resp[:first])),
		From:    decode(msg.Header.Get("From")),
		Subject: decode(msg.Header.Get("Subject")),
		Unread:  !strings.Contains(resp[:first], `\Seen`),
		Snippet: snippet(bodyText(msg.Header.Get("Content-Type"), msg.Header.Get("Content-Transfer-Encoding"), msg.Body), 400),
	}
	if t, err := msg.Header.Date(); err == nil {
		s.Date = t
	}
	return s, true
}

var (
	reTags  = regexp.MustCompile(`(?s)<(script|style)[^>]*>.*?</(script|style)>|<[^>]+>`)
	reSpace = regexp.MustCompile(`\s+`)
)

func snippet(s string, n int) string {
	s = reSpace.ReplaceAllString(strings.TrimSpace(s), " ")
	if r := []rune(s); len(r) > n {
		return string(r[:n]) + "…"
	}
	return s
}

// bodyText returns the readable text of a (possibly multipart, possibly truncated) body.
func bodyText(contentType, encoding string, body io.Reader) string {
	mt, params, err := mime.ParseMediaType(contentType)
	if err != nil {
		mt = "text/plain"
	}
	if strings.HasPrefix(mt, "multipart/") {
		mr := multipart.NewReader(body, params["boundary"])
		var plain, htmlText string
		for {
			p, err := mr.NextPart()
			if err != nil {
				break
			}
			t := bodyText(p.Header.Get("Content-Type"), p.Header.Get("Content-Transfer-Encoding"), p)
			ct, _, _ := mime.ParseMediaType(p.Header.Get("Content-Type"))
			switch {
			case strings.HasPrefix(ct, "multipart/") && t != "":
				plain = t
			case ct == "text/html":
				htmlText = t
			case ct == "" || ct == "text/plain":
				if plain == "" {
					plain = t
				}
			}
		}
		if plain != "" {
			return plain
		}
		return htmlText
	}
	var r io.Reader = body
	switch strings.ToLower(strings.TrimSpace(encoding)) {
	case "quoted-printable":
		r = quotedprintable.NewReader(body)
	case "base64":
		r = base64.NewDecoder(base64.StdEncoding, &stripNewlines{body})
	}
	b, _ := io.ReadAll(io.LimitReader(r, 20000))
	text := string(b)
	if mt == "text/html" {
		text = html.UnescapeString(reTags.ReplaceAllString(text, " "))
	}
	return text
}

// stripNewlines lets the base64 decoder read wrapped lines (and survive a cut-off tail).
type stripNewlines struct{ r io.Reader }

func (s *stripNewlines) Read(p []byte) (int, error) {
	n, err := s.r.Read(p)
	j := 0
	for i := 0; i < n; i++ {
		if p[i] != '\r' && p[i] != '\n' {
			p[j] = p[i]
			j++
		}
	}
	return j, err
}

func atoiOr(m []string) int {
	if len(m) < 2 {
		return 0
	}
	n, _ := strconv.Atoi(m[1])
	return n
}
