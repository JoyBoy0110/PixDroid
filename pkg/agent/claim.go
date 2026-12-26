package agent

import (
	"regexp"
	"strings"
)

var (
	reClaimAsk = regexp.MustCompile(`remind|alarm|timer|תזכ|מעורר|טיימר`)
	reClaim    = regexp.MustCompile(`\b(?:i'll|i will|i've|i have) (?:set|create|schedule|add)(?:d)?\b[^.?!]*\b(?:reminder|alarm|timer)\b|` +
		`\b(?:reminder|alarm|timer)(?: is| has been)? (?:set|created|scheduled)\b|(?:תזכורת|טיימר|שעון מעורר) (?:הוגדרה?|נקבעה?)`)
)

// claimsWithoutAction reports a reply that says a reminder, alarm or timer was set. The caller uses it only
// when no tool ran in the turn, so the claim cannot be true.
func claimsWithoutAction(request, reply string) bool {
	request = strings.ToLower(strings.TrimSpace(request))
	if !reClaimAsk.MatchString(request) || reQuestion.MatchString(request) {
		return false
	}
	return reClaim.MatchString(strings.ToLower(strings.ReplaceAll(reply, "’", "'")))
}

const claimCorrection = "You said it was set, but you called no tool, so nothing was set. Call the tool now. " +
	"If you cannot, say that it was not set."
