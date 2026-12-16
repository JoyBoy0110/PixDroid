package mail

import (
	"bufio"
	"net"
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestParseAddresses(t *testing.T) {
	got, err := ParseAddresses("a@x.com, Bob <b@y.org>;c@z.io")
	if err != nil || len(got) != 3 || got[1] != "b@y.org" {
		t.Fatalf("got %v err %v", got, err)
	}
	if _, err := ParseAddresses("not-an-address"); err == nil {
		t.Fatal("must reject a bad address")
	}
	if _, err := ParseAddresses("  "); err == nil {
		t.Fatal("must reject empty")
	}
}

func TestBuildHeaders(t *testing.T) {
	msg := string(build("me@x.com", Message{To: []string{"you@y.com"}, Subject: "Hi\r\nBcc: evil@z.com", Body: "שלום sup"}, time.Unix(0, 0)))
	if strings.Contains(msg, "\r\nBcc:") {
		t.Fatalf("header injection: %q", msg)
	}
	if !strings.Contains(msg, "Content-Transfer-Encoding: base64") || !strings.Contains(msg, "To: you@y.com") {
		t.Fatalf("bad message: %q", msg)
	}
}

// A tiny SMTP server that records the message, to check the whole conversation.
func fakeSMTP(t *testing.T) (port int, got chan string) {
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	got = make(chan string, 1)
	go func() {
		defer func() { _ = l.Close() }()
		c, err := l.Accept()
		if err != nil {
			return
		}
		defer func() { _ = c.Close() }()
		r := bufio.NewReader(c)
		w := func(s string) { _, _ = c.Write([]byte(s + "\r\n")) }
		w("220 fake ready")
		var data strings.Builder
		inData := false
		for {
			line, err := r.ReadString('\n')
			if err != nil {
				return
			}
			line = strings.TrimRight(line, "\r\n")
			if inData {
				if line == "." {
					inData = false
					got <- data.String()
					w("250 ok")
					continue
				}
				data.WriteString(line + "\n")
				continue
			}
			switch {
			case strings.HasPrefix(line, "EHLO"), strings.HasPrefix(line, "HELO"):
				w("250 fake")
			case strings.HasPrefix(line, "MAIL"), strings.HasPrefix(line, "RCPT"):
				w("250 ok")
			case line == "DATA":
				inData = true
				w("354 go")
			case line == "QUIT":
				w("221 bye")
				return
			default:
				w("250 ok")
			}
		}
	}()
	return l.Addr().(*net.TCPAddr).Port, got
}

func TestSendAgainstFakeServer(t *testing.T) {
	port, got := fakeSMTP(t)
	cfg := config.EmailConfig{Host: "127.0.0.1", Port: port, Username: "me@x.com"}
	err := send(cfg, Message{To: []string{"you@y.com"}, Subject: "hello", Body: "sup"}, true)
	if err != nil {
		t.Fatal(err)
	}
	select {
	case m := <-got:
		if !strings.Contains(m, "Subject: hello") || !strings.Contains(m, "To: you@y.com") {
			t.Fatalf("message = %q", m)
		}
	case <-time.After(3 * time.Second):
		t.Fatal("server never got the message")
	}
}

func TestSendNeedsSetup(t *testing.T) {
	if err := Send(config.EmailConfig{}, Message{To: []string{"a@b.co"}}); err == nil || !strings.Contains(err.Error(), "not set up") {
		t.Fatalf("want a not-set-up error, got %v", err)
	}
}
