package tools

import (
	"fmt"
	"regexp"
	"strings"
)

var (
	phoneNumberRe = regexp.MustCompile(`^[0-9+\-() #*]+$`)
	emailRe       = regexp.MustCompile(`^[^@\s]+@[^@\s]+\.[^@\s]+$`)
)

func init() {
	registerCategoryValidator(validateCommunicationParams,
		"dial", "call", "compose_sms", "compose_email", "send_whatsapp")
}

func validatePhoneNumber(phone string) error {
	if !phoneNumberRe.MatchString(phone) {
		return fmt.Errorf("invalid phone number: only digits, +, -, (), spaces, #, * are allowed")
	}
	return nil
}

func validateEmail(email string) error {
	if !emailRe.MatchString(email) {
		return fmt.Errorf("invalid email address: %s", email)
	}
	return nil
}

// phoneOrContact accepts either a phone number or a contact name (resolved on the phone).
func phoneOrContact(action string, args, params map[string]interface{}) error {
	phone := toString(args["phone_number"])
	name := strings.TrimSpace(toString(args["contact_name"]))
	if phone == "" && name == "" {
		return fmt.Errorf("%s requires phone_number or contact_name", action)
	}
	if phone != "" {
		if err := validatePhoneNumber(phone); err != nil {
			return err
		}
		params["phone_number"] = phone
		return nil
	}
	params["contact_name"] = name
	return nil
}

func validateCommunicationParams(action string, args map[string]interface{}) (map[string]interface{}, error) {
	params := make(map[string]interface{})

	switch action {
	case "dial", "call":
		if err := phoneOrContact(action, args, params); err != nil {
			return nil, err
		}

	case "compose_sms":
		if err := phoneOrContact(action, args, params); err != nil {
			return nil, err
		}
		if v := toString(args["message"]); v != "" {
			params["message"] = v
		}

	case "send_whatsapp":
		if err := phoneOrContact(action, args, params); err != nil {
			return nil, err
		}
		msg := strings.TrimSpace(toString(args["message"]))
		if msg == "" {
			return nil, fmt.Errorf("send_whatsapp requires message")
		}
		params["message"] = msg

	case "compose_email":
		to := toString(args["to"])
		if to == "" {
			return nil, fmt.Errorf("compose_email requires to")
		}
		if err := validateEmail(to); err != nil {
			return nil, err
		}
		params["to"] = to
		if v := toString(args["subject"]); v != "" {
			params["subject"] = v
		}
		if v := toString(args["body"]); v != "" {
			params["body"] = v
		}
		if b, ok := toBool(args["send"]); ok && b {
			params["send"] = true
		}
		if v := strings.TrimSpace(toString(args["account"])); v != "" {
			params["account"] = v
		}
	}

	return params, nil
}
