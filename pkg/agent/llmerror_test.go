package agent

import (
	"errors"
	"strings"
	"testing"
)

func TestShortLLMError(t *testing.T) {
	cases := map[string]string{
		`LLM call failed after retries: [openai] rate_limit: 413 Request Entity Too Large`: "Token limit reached. Switch model.",
		`LLM call failed after retries: 401 Unauthorized invalid api key`:                  "API key rejected. Check the model's key.",
		`LLM call failed after retries: context deadline exceeded`:                         "Model not responding. Switch model.",
		`LLM call failed after retries: dial tcp: connection refused`:                      "Model not responding. Switch model.",
		`LLM call failed after retries: weird thing`:                                       "Model error. Try again or switch model.",
		`something else broke`: "Error: something else broke",
	}
	for in, want := range cases {
		if got := shortLLMError("en", errors.New(in)); got != want {
			t.Errorf("%q -> %q, want %q", in, got, want)
		}
	}
}

func TestVisionFailureIsExplainedToTheUser(t *testing.T) {
	err := errors.New("LLM call failed after retries: vision models failed: Gemini – model not found (404), check the model name; Groq – key rejected [x]")
	got := shortLLMError("en", err)
	if !strings.Contains(got, "Gemini – model not found") || !strings.Contains(got, "Vision model") {
		t.Fatalf("got %q", got)
	}
}
