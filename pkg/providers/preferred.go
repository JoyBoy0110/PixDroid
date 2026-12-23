package providers

import "context"

type preferredKey struct{}

// WithPreferred asks for a saved model (by name or model id) to be tried first for this request.
// An unknown name is ignored.
func WithPreferred(ctx context.Context, name string) context.Context {
	if name == "" {
		return ctx
	}
	return context.WithValue(ctx, preferredKey{}, name)
}

func preferredFrom(ctx context.Context) string {
	s, _ := ctx.Value(preferredKey{}).(string)
	return s
}
