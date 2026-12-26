package dailyreview

import (
	"context"
	"errors"
	"testing"

	"github.com/stretchr/testify/assert"
)

func TestNotificationsFallBackToCounts(t *testing.T) {
	in := ComposeInput{
		Exec: func(context.Context, string, map[string]interface{}) (string, error) {
			return "3 notification(s), grouped by app, newest first:\nGmail:\n- [Sat 06:00] a - b\n- [Sat 05:00] c: d:\nWhatsApp:\n- [Sat 04:00] e\n", nil
		},
		Write: func(context.Context, string, string) (string, error) { return "", errors.New("rate limited") },
	}
	job, _ := jobFor(SectionNotifications)
	assert.Equal(t, "- Gmail: 2\n- WhatsApp: 1", runPart(context.Background(), in, SectionNotifications, job))
}
