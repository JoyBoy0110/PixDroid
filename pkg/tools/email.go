package tools

import (
	"context"
	"fmt"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/mail"
)

// EmailTool sends an email straight from the user's mail account (SMTP), with no screen opening.
// The account is read from the live config each time, so setting it up needs no restart.
type EmailTool struct {
	cfg *config.Config
}

func NewEmailTool(cfg *config.Config) *EmailTool { return &EmailTool{cfg: cfg} }

func (t *EmailTool) Name() string { return "send_email" }

func (t *EmailTool) Description() string {
	return "Send an email right now from the user's own mail account. Use it when the user says to SEND an email. " +
		"If they only ask you to write or draft one, show the text and ask whether to send it. Success means it was sent."
}

func (t *EmailTool) Parameters() map[string]interface{} {
	return map[string]interface{}{
		"type": "object",
		"properties": map[string]interface{}{
			"to":      map[string]interface{}{"type": "string", "description": "Recipient email address (several separated by commas)"},
			"subject": map[string]interface{}{"type": "string", "description": "Subject line"},
			"body":    map[string]interface{}{"type": "string", "description": "Email text"},
			"cc":      map[string]interface{}{"type": "string", "description": "Optional cc addresses"},
		},
		"required": []string{"to", "body"},
	}
}

func (t *EmailTool) Execute(ctx context.Context, args map[string]interface{}) *ToolResult {
	t.cfg.RLock()
	acct := t.cfg.Email
	t.cfg.RUnlock()
	if !acct.Configured() {
		return ErrorResult("No mail server is set up. Send with the android tool instead: action compose_email with send=true (it uses the account linked on the phone). Only if that fails, tell the user to add an account in Preferences → You and accounts.")
	}
	to, err := mail.ParseAddresses(toString(args["to"]))
	if err != nil {
		return ErrorResult(err.Error())
	}
	var cc []string
	if s := strings.TrimSpace(toString(args["cc"])); s != "" {
		if cc, err = mail.ParseAddresses(s); err != nil {
			return ErrorResult(err.Error())
		}
	}
	body := toString(args["body"])
	if strings.TrimSpace(body) == "" {
		return ErrorResult("send_email needs a body")
	}
	subject := strings.TrimSpace(toString(args["subject"]))
	if subject == "" {
		subject = "(no subject)"
	}
	if err := mail.Send(acct, mail.Message{To: to, Cc: cc, Subject: subject, Body: body}); err != nil {
		return ErrorResult(fmt.Sprintf("Email was NOT sent: %v", err))
	}
	return SilentResult(fmt.Sprintf("Email sent to %s.", strings.Join(to, ", ")))
}
