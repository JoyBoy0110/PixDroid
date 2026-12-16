// Package translate is a thin, tool-free LLM call used by the app's Translate screen:
// one short prompt, no history, so it answers fast and costs few tokens.
package translate

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

const maxChars = 4000

// Prompt builds the instruction. from may be empty or "auto" to let the model detect it.
func Prompt(from, to string) string {
	src := "the source language (detect it)"
	if from != "" && !strings.EqualFold(from, "auto") {
		src = from
	}
	return fmt.Sprintf(
		"You are a translation engine. Translate the user's text from %s into %s. "+
			"Output only the translation: no quotes, notes, explanations or transliteration. "+
			"Keep names, numbers, line breaks and tone. If the text is already in %s, return it unchanged.",
		src, to, to)
}

// Run translates text with the given provider.
func Run(ctx context.Context, p providers.LLMProvider, model, text, from, to string) (string, error) {
	text = strings.TrimSpace(text)
	if text == "" {
		return "", errors.New("nothing to translate")
	}
	if strings.TrimSpace(to) == "" {
		return "", errors.New("target language required")
	}
	if len([]rune(text)) > maxChars {
		text = string([]rune(text)[:maxChars])
	}
	ctx, cancel := context.WithTimeout(ctx, 30*time.Second)
	defer cancel()
	resp, err := p.Chat(ctx, []providers.Message{
		{Role: "system", Content: Prompt(from, to)},
		{Role: "user", Content: text},
	}, nil, model, map[string]interface{}{"temperature": 0.1})
	if err != nil {
		return "", err
	}
	out := strings.TrimSpace(resp.Content)
	if out == "" {
		return "", errors.New("the model returned nothing")
	}
	return out, nil
}
