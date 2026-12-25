package mail

import (
	"crypto/tls"
	"errors"
	"fmt"
	"io"
	"net"
	"strconv"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

// shortcut: ASCII terms only (Hebrew IMAP search needs literals); add them if a local shop's mail is missed.
var shippingTerms = []string{
	"FROM aliexpress", "FROM cainiao", "FROM ksp", "FROM israelpost", "FROM hfd", "FROM dhl", "FROM fedex", "FROM ups.com",
	"SUBJECT shipped", "SUBJECT tracking", "SUBJECT delivery", "SUBJECT package", "SUBJECT parcel", "SUBJECT shipment",
}

// Shipping reads the newest mails of the last days that look like they are about a parcel, whole and read-only.
func Shipping(acct config.EmailConfig, days, limit int) ([]Full, error) {
	if !acct.Configured() {
		return nil, errors.New("no mail account is set up")
	}
	var out []Full
	err := withSecret(acct, func(a config.EmailConfig) error {
		d := &net.Dialer{Timeout: 15 * time.Second}
		conn, err := tls.DialWithDialer(d, "tcp", net.JoinHostPort(IMAPHost(a.Host), "993"), &tls.Config{MinVersion: tls.VersionTLS12})
		if err != nil {
			return fmt.Errorf("could not reach the mail server: %w", err)
		}
		defer conn.Close()
		_ = conn.SetDeadline(time.Now().Add(60 * time.Second))
		out, err = shippingOver(conn, a, time.Now().AddDate(0, 0, -days), limit)
		return err
	})
	return out, err
}

func shippingOver(conn io.ReadWriter, acct config.EmailConfig, since time.Time, limit int) ([]Full, error) {
	c, err := openInbox(conn, acct, maxMessage)
	if err != nil {
		return nil, err
	}
	// IMAP's OR takes exactly two keys, so n terms need n-1 ORs in front.
	crit := strings.Repeat("OR ", len(shippingTerms)-1) + strings.Join(shippingTerms, " ")
	lines, err := c.run("UID SEARCH SINCE " + since.Format("02-Jan-2006") + " " + crit)
	if err != nil {
		return nil, err
	}
	var ids []string
	for _, l := range lines {
		if m := reSearch.FindStringSubmatch(l); m != nil {
			ids = append(ids, strings.Fields(m[1])...)
		}
	}
	if len(ids) > limit {
		ids = ids[len(ids)-limit:]
	}
	var out []Full
	for i := len(ids) - 1; i >= 0; i-- { // newest first
		resp, err := c.run("UID FETCH " + ids[i] + " (BODY.PEEK[])")
		if err != nil {
			continue
		}
		joined := strings.Join(resp, "\n")
		first, last := strings.Index(joined, "\x00"), strings.LastIndex(joined, "\x00")
		if first < 0 || last <= first {
			continue
		}
		uid, _ := strconv.Atoi(ids[i])
		if f, err := ParseFull(joined[first+1:last], false, uid); err == nil {
			out = append(out, *f)
		}
	}
	_, _ = c.run("LOGOUT")
	return out, nil
}
