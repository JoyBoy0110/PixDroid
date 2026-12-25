package providers

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"strings"

	anyllm "github.com/mozilla-ai/any-llm-go"
	"github.com/mozilla-ai/any-llm-go/providers/anthropic"
	"github.com/mozilla-ai/any-llm-go/providers/gemini"
	"github.com/mozilla-ai/any-llm-go/providers/openai"
)

// AnyLLMAdapter wraps an any-llm-go provider to implement LLMProvider.
type AnyLLMAdapter struct {
	provider     anyllm.Provider // any-llm-go Provider interface
	defaultModel string          // e.g. "openai/gpt-5.2-chat-latest"
	modelName    string          // e.g. "gpt-5.2-chat-latest" (passed per-request)
}

// isCustomEndpoint reports whether baseURL points at a third-party OpenAI-compatible
// service (Groq, OpenRouter, Ollama, ...) rather than OpenAI itself.
func isCustomEndpoint(baseURL string) bool {
	return baseURL != "" && !strings.Contains(baseURL, "api.openai.com")
}

// resolveModel decides which provider client to use and which model name is sent to the API.
//
// The model string is "provider/model_name", but the provider tag is only stripped where
// the target API needs it:
//   - anthropic/, claude/, gemini/, google/ select their native client and are always stripped.
//   - openai/ with no base URL (or api.openai.com) selects the OpenAI client and is stripped.
//   - With a custom base URL (Groq, OpenRouter, Ollama, ...) the string is sent exactly as
//     typed, so model IDs that contain slashes (e.g. "openai/gpt-oss-120b") work as written.
//
// It returns an empty provider name when no provider can be determined.
func resolveModel(model, baseURL string) (providerName, modelName string) {
	if tag, rest, ok := strings.Cut(model, "/"); ok {
		if canonical, aliased := providerAliases[tag]; aliased {
			tag = canonical
		}
		switch tag {
		case "anthropic", "gemini":
			return tag, rest
		case "openai":
			if !isCustomEndpoint(baseURL) {
				return "openai", rest
			}
		}
	}
	if isCustomEndpoint(baseURL) {
		return "openai", model
	}
	// No provider tag and no custom endpoint: a bare vendor model name still says who serves it.
	lower := strings.ToLower(model)
	switch {
	case strings.HasPrefix(lower, "gemini"):
		return "gemini", model
	case strings.HasPrefix(lower, "claude"):
		return "anthropic", model
	}
	return "", model
}

// providerAliases maps convenience names to canonical provider names.
var providerAliases = map[string]string{
	"claude": "anthropic",
	"google": "gemini",
}

// NewAnyLLMAdapter creates an AnyLLMAdapter from a model string (provider/model_name),
// an API key, and an optional base URL override.
func NewAnyLLMAdapter(model, apiKey, baseURL string) (*AnyLLMAdapter, error) {
	providerName, modelName := resolveModel(model, baseURL)
	if providerName == "" {
		return nil, fmt.Errorf("cannot determine provider for model %q: use provider/model (e.g. openai/gpt-4o, anthropic/claude-sonnet-4-6, gemini/gemini-3.1-flash), or set a base URL to use any OpenAI-compatible service with the exact model name", model)
	}

	p, err := createAnyLLMProvider(providerName, apiKey, baseURL)
	if err != nil {
		return nil, fmt.Errorf("creating provider %q: %w", providerName, err)
	}

	return &AnyLLMAdapter{
		provider:     p,
		defaultModel: model,
		modelName:    modelName,
	}, nil
}

// createAnyLLMProvider creates the appropriate any-llm-go provider by name.
func createAnyLLMProvider(name, apiKey, baseURL string) (anyllm.Provider, error) {
	var opts []anyllm.Option
	if apiKey != "" {
		opts = append(opts, anyllm.WithAPIKey(apiKey))
	}
	if baseURL != "" {
		opts = append(opts, anyllm.WithBaseURL(baseURL))
	}

	switch name {
	case "anthropic":
		return anthropic.New(opts...)
	case "gemini":
		return gemini.New(opts...)
	case "openai":
		return openai.New(opts...)
	default:
		return nil, fmt.Errorf("unsupported provider %q (use openai with base_url for OpenAI-compatible providers)", name)
	}
}

// Chat implements LLMProvider.
func (a *AnyLLMAdapter) Chat(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}) (*LLMResponse, error) {
	params := a.buildParams(messages, tools, options)

	result, err := a.provider.Completion(ctx, params)
	if err != nil {
		if rec, ok := recoverToolUseFailed(err, tools); ok {
			return rec, nil
		}
		return nil, err
	}

	return convertAnyLLMResult(result), nil
}

// buildParams converts a request into any-llm-go completion params.
func (a *AnyLLMAdapter) buildParams(messages []Message, tools []ToolDefinition, options map[string]interface{}) anyllm.CompletionParams {
	params := anyllm.CompletionParams{
		Model:    a.modelName,
		Messages: convertMessagesToAnyLLM(messages),
		Tools:    convertToolsToAnyLLM(tools),
	}
	switch v := options["max_tokens"].(type) {
	case int:
		params.MaxTokens = &v
	case float64:
		mt := int(v)
		params.MaxTokens = &mt
	}
	if temperature, ok := options["temperature"].(float64); ok {
		params.Temperature = &temperature
	}
	return params
}

// ChatStream implements StreamingProvider. Tool-call fragments are stitched together
// (a new call starts when a fragment carries an ID; otherwise it extends the last call).
// If a tool call's arguments are not valid JSON the caller should fall back to Chat.
func (a *AnyLLMAdapter) ChatStream(ctx context.Context, messages []Message, tools []ToolDefinition, model string, options map[string]interface{}, onDelta func(string)) (*LLMResponse, error) {
	chunks, errs := a.provider.CompletionStream(ctx, a.buildParams(messages, tools, options))

	var content strings.Builder
	var calls []*ToolCall
	resp := &LLMResponse{}
	for chunk := range chunks {
		if chunk.Usage != nil {
			resp.Usage = &UsageInfo{
				PromptTokens:     chunk.Usage.PromptTokens,
				CompletionTokens: chunk.Usage.CompletionTokens,
				TotalTokens:      chunk.Usage.TotalTokens,
			}
		}
		for _, ch := range chunk.Choices {
			if ch.Delta.Content == "" && onDelta != nil {
				onDelta("") // any chunk is a sign of life for the stall guard
			}
			if ch.Delta.Content != "" {
				content.WriteString(ch.Delta.Content)
				if onDelta != nil {
					onDelta(ch.Delta.Content)
				}
			}
			for _, tc := range ch.Delta.ToolCalls {
				if len(calls) == 0 || (tc.ID != "" && tc.ID != calls[len(calls)-1].ID) {
					calls = append(calls, &ToolCall{
						ID:       tc.ID,
						Name:     tc.Function.Name,
						Function: &FunctionCall{Name: tc.Function.Name, Arguments: tc.Function.Arguments},
					})
					continue
				}
				last := calls[len(calls)-1]
				if tc.Function.Name != "" && last.Name == "" {
					last.Name = tc.Function.Name
					last.Function.Name = tc.Function.Name
				}
				// Anthropic repeats the ID with everything so far; others send only the new piece.
				if tc.ID != "" && strings.HasPrefix(tc.Function.Arguments, last.Function.Arguments) {
					last.Function.Arguments = tc.Function.Arguments
				} else {
					last.Function.Arguments += tc.Function.Arguments
				}
			}
			if ch.FinishReason != "" {
				resp.FinishReason = ch.FinishReason
			}
		}
	}
	select {
	case err := <-errs:
		if err != nil {
			if rec, ok := recoverToolUseFailed(err, tools); ok {
				return rec, nil
			}
			return nil, err
		}
	default:
	}
	// Some providers close the stream on cancel without an error: an unfinished reply is not an answer,
	// and the stall guard needs the error to ask again.
	if ctx.Err() != nil && resp.FinishReason == "" {
		return nil, ctx.Err()
	}

	// A provider that never streamed the call it stopped for: let the caller ask again without streaming.
	if resp.FinishReason == "tool_calls" && len(calls) == 0 {
		return nil, errors.New("stream: tool call missing")
	}
	resp.Content = content.String()
	for _, c := range calls {
		args := map[string]interface{}{}
		if strings.TrimSpace(c.Function.Arguments) != "" {
			if err := json.Unmarshal([]byte(c.Function.Arguments), &args); err != nil {
				return nil, fmt.Errorf("stream: invalid tool arguments for %s: %w", c.Name, err)
			}
		}
		c.Arguments = args
		resp.ToolCalls = append(resp.ToolCalls, *c)
	}
	return resp, nil
}

// GetDefaultModel implements LLMProvider.
func (a *AnyLLMAdapter) GetDefaultModel() string {
	return a.defaultModel
}

// recentImageWindow is how many of the newest messages may still carry pictures.
const recentImageWindow = 3

// convertMessagesToAnyLLM converts internal messages to any-llm-go messages.
func convertMessagesToAnyLLM(messages []Message) []anyllm.Message {
	result := make([]anyllm.Message, 0, len(messages))
	for i, msg := range messages {
		// Only the latest messages keep their pictures (the same window hasImage uses to pick a vision model).
		// An older picture is already described in the text ("[Image: path]"); sending it again would turn the
		// message into a content array, which text-only models reject with "content must be a string".
		if len(msg.Media) > 0 && i < len(messages)-recentImageWindow {
			msg.Media = nil
		}
		m := anyllm.Message{
			Role: msg.Role,
		}

		// Tool result messages
		if msg.ToolCallID != "" {
			m.Role = anyllm.RoleTool
			m.Content = msg.Content
			m.ToolCallID = msg.ToolCallID
			result = append(result, m)
			continue
		}

		// Build content: plain text or multimodal
		if len(msg.Media) > 0 {
			// Multimodal: text + images as ContentPart slice
			var parts []anyllm.ContentPart
			if msg.Content != "" {
				parts = append(parts, anyllm.ContentPart{
					Type: "text",
					Text: msg.Content,
				})
			}
			for _, mediaURL := range msg.Media {
				parts = append(parts, anyllm.ContentPart{
					Type:     "image_url",
					ImageURL: &anyllm.ImageURL{URL: mediaURL},
				})
			}
			m.Content = parts
		} else {
			m.Content = msg.Content
		}

		// Assistant messages with tool calls
		if len(msg.ToolCalls) > 0 {
			m.ToolCalls = make([]anyllm.ToolCall, 0, len(msg.ToolCalls))
			for _, tc := range msg.ToolCalls {
				name := ""
				args := ""
				if tc.Function != nil {
					name = tc.Function.Name
					args = tc.Function.Arguments
				}
				if name == "" {
					name = tc.Name
				}
				if args == "" && tc.Arguments != nil {
					argsJSON, _ := json.Marshal(tc.Arguments)
					args = string(argsJSON)
				}
				m.ToolCalls = append(m.ToolCalls, anyllm.ToolCall{
					ID:   tc.ID,
					Type: "function",
					Function: anyllm.FunctionCall{
						Name:      name,
						Arguments: args,
					},
				})
			}
		}

		result = append(result, m)
	}
	return result
}

// convertToolsToAnyLLM converts internal tool definitions to any-llm-go tools.
func convertToolsToAnyLLM(tools []ToolDefinition) []anyllm.Tool {
	result := make([]anyllm.Tool, 0, len(tools))
	for _, t := range tools {
		result = append(result, anyllm.Tool{
			Type: "function",
			Function: anyllm.Function{
				Name:        t.Function.Name,
				Description: t.Function.Description,
				Parameters:  t.Function.Parameters,
			},
		})
	}
	return result
}

// convertAnyLLMResult converts an any-llm-go ChatCompletion to our LLMResponse.
func convertAnyLLMResult(result *anyllm.ChatCompletion) *LLMResponse {
	if len(result.Choices) == 0 {
		return &LLMResponse{}
	}

	choice := result.Choices[0]
	resp := &LLMResponse{
		Content:      choice.Message.ContentString(),
		FinishReason: choice.FinishReason,
	}

	// Convert tool calls
	for _, tc := range choice.Message.ToolCalls {
		var args map[string]interface{}
		_ = json.Unmarshal([]byte(tc.Function.Arguments), &args)

		resp.ToolCalls = append(resp.ToolCalls, ToolCall{
			ID:        tc.ID,
			Name:      tc.Function.Name,
			Arguments: args,
			Function: &FunctionCall{
				Name:      tc.Function.Name,
				Arguments: tc.Function.Arguments,
			},
		})
	}

	// Convert usage
	if result.Usage != nil {
		resp.Usage = &UsageInfo{
			PromptTokens:     result.Usage.PromptTokens,
			CompletionTokens: result.Usage.CompletionTokens,
			TotalTokens:      result.Usage.TotalTokens,
		}
	}

	return resp
}
