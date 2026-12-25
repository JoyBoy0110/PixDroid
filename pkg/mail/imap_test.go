package mail

import (
	"bufio"
	"fmt"
	"net"
	"strings"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

const plainMail = "From: =?UTF-8?Q?Dana_Levi?= <dana@example.com>\r\nSubject: Dentist appointment\r\nDate: Thu, 17 Dec 2026 09:30:00 +0200\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\nYour appointment is on Sunday 20 Dec at 10:00=2C clinic on Herzl 5.\r\n"

const multiMail = "From: shop@example.com\r\nSubject: Sale\r\nDate: Thu, 17 Dec 2026 08:00:00 +0200\r\nContent-Type: multipart/alternative; boundary=XX\r\n\r\n--XX\r\nContent-Type: text/html\r\n\r\n<html><style>p{}</style><p>50% off &amp; more</p></html>\r\n--XX--\r\n"

// fakeIMAP answers the few commands the reader uses.
func fakeIMAP(t *testing.T, conn net.Conn) {
	r := bufio.NewReader(conn)
	fmt.Fprint(conn, "* OK ready\r\n")
	for {
		line, err := r.ReadString('\n')
		if err != nil {
			return
		}
		f := strings.SplitN(strings.TrimSpace(line), " ", 3)
		tag, cmd := f[0], strings.ToUpper(f[1])
		if cmd == "UID" {
			f = append([]string{tag}, strings.SplitN(f[2], " ", 2)...)
			cmd = strings.ToUpper(f[1])
		}
		switch cmd {
		case "SEARCH":
			fmt.Fprint(conn, "* SEARCH 4 7\r\n")
		case "FETCH":
			// All ids must come in one request.
			ids := strings.Split(strings.Fields(f[2])[0], ",")
			if strings.Contains(f[2], "<0.6000>") && len(ids) != 2 {
				fmt.Fprintf(conn, "%s BAD one request expected\r\n", tag)
				continue
			}
			for _, id := range ids {
				body, flags := plainMail, `(\Seen)`
				if id == "7" {
					body, flags = multiMail, "()"
				}
				fmt.Fprintf(conn, "* 1 FETCH (UID %s FLAGS %s BODY[]<0> {%d}\r\n%s)\r\n", id, flags, len(body), body)
			}
		}
		fmt.Fprintf(conn, "%s OK done\r\n", tag)
	}
}

func TestRecentReadsHeadersBodyAndFlags(t *testing.T) {
	a, b := net.Pipe()
	defer a.Close()
	go fakeIMAP(t, b)
	_ = a.SetDeadline(time.Now().Add(5 * time.Second))
	got, err := recentOver(a, config.EmailConfig{Username: "me@example.com", Password: `pa"ss`}, ReadOptions{}, time.Date(2026, 12, 18, 12, 0, 0, 0, time.UTC))
	if err != nil || len(got) != 2 {
		t.Fatalf("%v %+v", err, got)
	}
	// newest (highest id) first
	if got[0].Subject != "Sale" || !got[0].Unread || !strings.Contains(got[0].Snippet, "50% off & more") || strings.Contains(got[0].Snippet, "<") {
		t.Fatalf("html mail: %+v", got[0])
	}
	if got[0].UID != 7 || got[1].UID != 4 {
		t.Fatalf("uids: %d %d", got[0].UID, got[1].UID)
	}
	m := got[1]
	if m.Unread || m.From != "Dana Levi <dana@example.com>" || m.Subject != "Dentist appointment" || !strings.Contains(m.Snippet, "Sunday 20 Dec at 10:00, clinic") {
		t.Fatalf("plain mail: %+v", m)
	}
}

func TestIMAPHostFromSMTPHost(t *testing.T) {
	for in, want := range map[string]string{
		"smtp.gmail.com": "imap.gmail.com", "smtp-mail.outlook.com": "outlook.office365.com",
		"smtp.mail.yahoo.com": "imap.mail.yahoo.com", "imap.example.com": "imap.example.com",
	} {
		if got := IMAPHost(in); got != want {
			t.Errorf("%s -> %s, want %s", in, got, want)
		}
	}
}

const withPDF = "From: a@example.com\r\nSubject: Invoice\r\nDate: Thu, 17 Dec 2026 08:00:00 +0200\r\nContent-Type: multipart/mixed; boundary=YY\r\n\r\n--YY\r\nContent-Type: text/plain\r\n\r\nSee attached.\r\n--YY\r\nContent-Type: application/pdf; name=\"ticket.pdf\"\r\nContent-Disposition: attachment; filename=\"ticket.pdf\"\r\nContent-Transfer-Encoding: base64\r\n\r\nSGVsbG8gUERG\r\n--YY--\r\n"

func TestParseFullFindsTextAndAttachments(t *testing.T) {
	f, err := ParseFull(withPDF, true, 9)
	if err != nil || f.Text != "See attached." || len(f.Attachments) != 1 {
		t.Fatalf("%+v %v", f, err)
	}
	a := f.Attachments[0]
	if a.Name != "ticket.pdf" || a.Type != "application/pdf" || string(a.Data) != "Hello PDF" {
		t.Fatalf("%+v", a)
	}
}
