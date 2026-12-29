package ai

import (
	"bytes"
	"encoding/json"
	"errors"
	"net/http"
	"strings"
)

// googleAPI is the Gemini API of Google AI Studio (v1beta).
type googleAPI struct{ url string }

const (
	googleURL = "https://generativelanguage.googleapis.com/v1beta"
	// googleModel is Gemini Helium: stable, and the most capable model with a free tier when it was chosen, on
	// 2026-12-29. Free, it answers 20 questions a day, and it is often overloaded.
	// The app asks the same one (GeminiApi.kt).
	googleModel = "gemini-helium"
)

func (g googleAPI) header(key string) http.Header { return http.Header{"X-Goog-Api-Key": {key}} }

func (g googleAPI) check(key string) (method, url string, header http.Header) {
	return http.MethodGet, g.url + "/models/" + googleModel, g.header(key)
}

type googlePart struct {
	Text string `json:"text"`
	// Thought marks a part that is the model's reasoning, not its answer.
	Thought bool `json:"thought,omitempty"`
}

type googleContent struct {
	Role  string       `json:"role,omitempty"`
	Parts []googlePart `json:"parts"`
}

type googleQuestion struct {
	SystemInstruction googleContent   `json:"systemInstruction"`
	Contents          []googleContent `json:"contents"`
	GenerationConfig  googleConfig    `json:"generationConfig"`
}

// googleConfig has no temperature: these models ignore it.
type googleConfig struct {
	MaxOutputTokens  int            `json:"maxOutputTokens"`
	ThinkingConfig   googleThinking `json:"thinkingConfig"`
	ResponseMIMEType string         `json:"responseMimeType"`
}

type googleThinking struct {
	ThinkingLevel string `json:"thinkingLevel"`
}

func (g googleAPI) ask(key string, q Question) (url string, header http.Header, body any) {
	return g.url + "/models/" + googleModel + ":generateContent", g.header(key), googleQuestion{
		SystemInstruction: googleContent{Parts: []googlePart{{Text: q.Instructions}}},
		Contents:          []googleContent{{Role: "user", Parts: []googlePart{{Text: q.Input}}}},
		// Someone is waiting: it thinks little.
		GenerationConfig: googleConfig{MaxOutputTokens: q.MaxTokens, ThinkingConfig: googleThinking{"LOW"}, ResponseMIMEType: "application/json"},
	}
}

func (g googleAPI) answer(body []byte) (string, error) {
	var a struct {
		Candidates []struct {
			Content      googleContent `json:"content"`
			FinishReason string        `json:"finishReason"`
		} `json:"candidates"`
	}
	if json.Unmarshal(body, &a) != nil {
		return "", errors.New("not the API's JSON")
	}
	if len(a.Candidates) == 0 {
		return "", errNoAnswer
	}
	if a.Candidates[0].FinishReason != "STOP" {
		return "", errCut
	}
	var text strings.Builder
	for _, p := range a.Candidates[0].Content.Parts {
		if !p.Thought {
			text.WriteString(p.Text)
		}
	}
	return text.String(), nil
}

// badKey: a key that is wrong, expired or deleted is a 400 with this reason.
func (g googleAPI) badKey(status int, body []byte) bool {
	return status == http.StatusBadRequest && bytes.Contains(body, []byte("API_KEY_INVALID"))
}
