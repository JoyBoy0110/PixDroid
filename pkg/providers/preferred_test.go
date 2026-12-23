package providers

import (
	"context"
	"testing"

	"github.com/stretchr/testify/assert"
)

func TestPreferredModelIsTriedFirst(t *testing.T) {
	m := &Manager{entries: []entry{{name: "main", model: "a"}, {name: "fast", model: "b"}}}
	assert.Equal(t, "main", m.order(context.Background())[0].name)
	assert.Equal(t, "main", m.order(WithPreferred(context.Background(), "unknown"))[0].name)

	got := m.order(WithPreferred(context.Background(), "Fast"))
	assert.Equal(t, []string{"fast", "main"}, []string{got[0].name, got[1].name})

	m.auto = true
	got = m.order(WithPreferred(context.Background(), "b"))
	assert.Equal(t, "fast", got[0].name)
	assert.Len(t, got, 2)
}
