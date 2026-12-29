package ai

import (
	"encoding/json"
	"errors"
	"net/http"
	"strings"
)

// mistralAPI is the API of Mistral AI (v1, chat completions), asked as the app does (MistralChat.kt).
type mistralAPI struct{ url string }

const (
	mistralURL   = "https://api.mistral.ai/v1"
	mistralModel = "mistral-small-2603"
)

func (m mistralAPI) header(key string) http.Header {
	return http.Header{"Authorization": {"Bearer " + key}}
}

func (m mistralAPI) check(key string) (method, url string, header http.Header) {
	return http.MethodGet, m.url + "/models/" + mistralModel, m.header(key)
}

type mistralMessage struct {
	Role    string `json:"role"`
	Content string `json:"content"`
}

type mistralQuestion struct {
	Model     string           `json:"model"`
	Messages  []mistralMessage `json:"messages"`
	MaxTokens int              `json:"max_tokens"`
	// Temperature is 0: the same answer for the same text.
	Temperature     float64       `json:"temperature"`
	ReasoningEffort string        `json:"reasoning_effort"`
	ResponseFormat  mistralFormat `json:"response_format"`
}

type mistralFormat struct {
	Type string `json:"type"`
}

func (m mistralAPI) ask(key string, q Question) (url string, header http.Header, body any) {
	return m.url + "/chat/completions", m.header(key), mistralQuestion{
		Model: mistralModel, Messages: []mistralMessage{{"system", q.Instructions}, {"user", q.Input}}, MaxTokens: q.MaxTokens,
		// This model thinks at length or not at all, and someone is waiting.
		ReasoningEffort: "none", ResponseFormat: mistralFormat{"json_object"},
	}
}

func (m mistralAPI) answer(body []byte) (string, error) {
	var a struct {
		Choices []struct {
			Message      struct{ Content json.RawMessage } `json:"message"`
			FinishReason string                            `json:"finish_reason"`
		} `json:"choices"`
	}
	if json.Unmarshal(body, &a) != nil {
		return "", errors.New("not the API's JSON")
	}
	if len(a.Choices) == 0 {
		return "", errNoAnswer
	}
	if a.Choices[0].FinishReason != "stop" {
		return "", errCut
	}
	// The text comes as a string, or in chunks when there are thoughts too.
	var text string
	if json.Unmarshal(a.Choices[0].Message.Content, &text) == nil {
		return text, nil
	}
	var chunks []struct{ Type, Text string }
	if json.Unmarshal(a.Choices[0].Message.Content, &chunks) != nil {
		return "", errNoAnswer
	}
	var joined strings.Builder
	for _, c := range chunks {
		if c.Type == "text" {
			joined.WriteString(c.Text)
		}
	}
	return joined.String(), nil
}

func (m mistralAPI) badKey(int, []byte) bool { return false }
