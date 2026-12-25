package providers

import (
	"context"
	"errors"
	"net/http"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/anthropics/anthropic-sdk-go"
	"github.com/openai/openai-go"
)

// maxRetryWait is the longest server-requested wait worth sitting through before giving up.
const maxRetryWait = 30 * time.Second

// "Please try again in 7.66s" (Groq) puts the wait in the message.
var tryAgainRe = regexp.MustCompile(`try again in ((?:[0-9.]+(?:ms|h|m|s))+)`)

// apiResponse returns the HTTP status and response of a wrapped SDK error (0 if there is none).
func apiResponse(err error) (int, *http.Response) {
	var oe *openai.Error
	if errors.As(err, &oe) {
		return oe.StatusCode, oe.Response
	}
	var ae *anthropic.Error
	if errors.As(err, &ae) {
		return ae.StatusCode, ae.Response
	}
	return 0, nil
}

// retryHint is how long the server asked us to wait, if it said.
func retryHint(err error) (time.Duration, bool) {
	if err == nil {
		return 0, false
	}
	if _, resp := apiResponse(err); resp != nil {
		for header, unit := range map[string]time.Duration{"Retry-After-Ms": time.Millisecond, "Retry-After": time.Second} {
			if n, perr := strconv.ParseFloat(resp.Header.Get(header), 64); perr == nil && n >= 0 {
				return time.Duration(n * float64(unit)), true
			}
		}
	}
	if m := tryAgainRe.FindStringSubmatch(err.Error()); m != nil {
		if d, perr := time.ParseDuration(strings.TrimRight(m[1], ".")); perr == nil {
			return d, true
		}
	}
	return 0, false
}

// Transient reports whether err is a passing problem (rate limit, overload, outage, timeout) that
// Manager already retries by itself, so callers must not repeat the whole request for it.
func Transient(err error) bool {
	if err == nil || errors.Is(err, context.Canceled) || errors.Is(err, errEmptyReply) {
		return false
	}
	if status, _ := apiResponse(err); status != 0 {
		return status == http.StatusRequestTimeout || status == http.StatusTooManyRequests || status >= 500
	}
	if errors.Is(err, context.DeadlineExceeded) {
		return true
	}
	s := strings.ToLower(err.Error())
	has := func(words ...string) bool {
		for _, w := range words {
			if strings.Contains(s, w) {
				return true
			}
		}
		return false
	}
	if has("413", "too large", "401", "403", "404", "unauthorized", "forbidden", "invalid api key", "invalid_api_key", "not found") {
		return false
	}
	return has("429", "rate limit", "rate_limit", "overloaded", "capacity", "500", "502", "503", "504", "unavailable",
		"internal server", "bad gateway", "timeout", "timed out", "deadline", "connection", "eof", "reset by peer", "no such host", "network")
}
