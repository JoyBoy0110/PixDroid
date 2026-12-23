package tools

import "context"

// Blocked lists what the active assistant mode switched off for one request. A name is an
// android action category ("media", "web", ...). "web" also covers the web tools.
type Blocked map[string]bool

type blockedKey struct{}

// WithBlocked attaches the switched-off categories to a request context.
func WithBlocked(ctx context.Context, b Blocked) context.Context {
	if len(b) == 0 {
		return ctx
	}
	return context.WithValue(ctx, blockedKey{}, b)
}

// BlockedFrom returns the switched-off categories of a request, or nil.
func BlockedFrom(ctx context.Context) Blocked {
	b, _ := ctx.Value(blockedKey{}).(Blocked)
	return b
}

// Refuses reports whether a call to the named tool is switched off.
func (b Blocked) Refuses(name string, args map[string]interface{}) bool {
	switch name {
	case "web_search", "web_fetch":
		return b["web"]
	case "android":
		action, _ := args["action"].(string)
		return b[ActionCategory(action)]
	}
	return false
}
