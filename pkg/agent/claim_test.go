package agent

import (
	"testing"

	"github.com/stretchr/testify/assert"
)

func TestClaimWithoutAction(t *testing.T) {
	ask := "reminder of the 2 minutes saying walking"
	assert.True(t, claimsWithoutAction(ask, "I'll set a reminder for you in 2 minutes that says “walking”."))
	assert.True(t, claimsWithoutAction(ask, "Reminder set."))
	assert.True(t, claimsWithoutAction("set an alarm for 7", "I’ve set your alarm for 7."))
	assert.False(t, claimsWithoutAction(ask, "What time should I set the reminder for?"))
	assert.False(t, claimsWithoutAction(ask, "I couldn't set the reminder."))
	assert.False(t, claimsWithoutAction("did you set my reminder", "Yes, the reminder is set."))
}
