package ai

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

const testKey = "test-key-of-anna"

// exchange is a service that answers status and body to everything, and what it was sent.
type exchange struct {
	client *Client
	method string
	path   string
	header http.Header
	body   map[string]any
}

func answering(t *testing.T, status int, body string) *exchange {
	t.Helper()
	x := &exchange{}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		x.method, x.path, x.header, x.body = r.Method, r.URL.String(), r.Header, nil
		b, _ := io.ReadAll(r.Body)
		_ = json.Unmarshal(b, &x.body) // a GET has none
		w.WriteHeader(status)
		_, _ = io.WriteString(w, body)
	}))
	t.Cleanup(server.Close)
	x.client = newClient(server.URL, server.URL)
	x.client.pauses = nil
	return x
}

func at(v any, path ...any) any {
	for _, p := range path {
		switch p := p.(type) {
		case string:
			m, _ := v.(map[string]any)
			v = m[p]
		case int:
			l, _ := v.([]any)
			if p >= len(l) {
				return nil
			}
			v = l[p]
		}
	}
	return v
}

var question = Question{Instructions: "read it", Input: "domani latte", MaxTokens: 100}

// What Gemini is asked: the instructions apart from the text, JSON back, the key in a header and never in the address.
func TestGoogle(t *testing.T) {
	x := answering(t, 200, `{"candidates":[{"finishReason":"STOP","content":{"parts":[{"text":"hmm","thought":true},{"text":"{\"a\":"},{"text":"1}"}]}}]}`)
	answer, err := x.client.Ask(t.Context(), cloud.AIGoogle, testKey, question)
	if err != nil || answer != `{"a":1}` {
		t.Fatalf("answer %q, %v", answer, err)
	}
	if x.method != "POST" || x.path != "/models/"+googleModel+":generateContent" || x.header.Get("X-Goog-Api-Key") != testKey {
		t.Errorf("%s %s %v", x.method, x.path, x.header)
	}
	if at(x.body, "systemInstruction", "parts", 0, "text") != "read it" || at(x.body, "contents", 0, "parts", 0, "text") != "domani latte" ||
		at(x.body, "generationConfig", "responseMimeType") != "application/json" || at(x.body, "generationConfig", "maxOutputTokens") != 100.0 {
		t.Errorf("asked %v", x.body)
	}
	if err = x.client.Check(t.Context(), cloud.AIGoogle, testKey); err != nil || x.method != "GET" || x.path != "/models/"+googleModel || x.body != nil {
		t.Errorf("check: %v, %s %s %v", err, x.method, x.path, x.body)
	}
	bad := answering(t, 400, `{"error":{"code":400,"status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}`)
	if err = bad.client.Check(t.Context(), cloud.AIGoogle, testKey); !errors.Is(err, cloud.ErrAIKeyRejected) {
		t.Errorf("an invalid key: %v", err)
	}
}

func TestMistral(t *testing.T) {
	x := answering(t, 200, `{"choices":[{"finish_reason":"stop","message":{"content":"{\"a\":1}"}}]}`)
	answer, err := x.client.Ask(t.Context(), cloud.AIMistral, testKey, question)
	if err != nil || answer != `{"a":1}` {
		t.Fatalf("answer %q, %v", answer, err)
	}
	if x.method != "POST" || x.path != "/chat/completions" || x.header.Get("Authorization") != "Bearer "+testKey {
		t.Errorf("%s %s %v", x.method, x.path, x.header)
	}
	if at(x.body, "messages", 0, "role") != "system" || at(x.body, "messages", 0, "content") != "read it" || at(x.body, "messages", 1, "content") != "domani latte" ||
		at(x.body, "response_format", "type") != "json_object" || at(x.body, "temperature") != 0.0 {
		t.Errorf("asked %v", x.body)
	}
	chunks := answering(t, 200, `{"choices":[{"finish_reason":"stop","message":{"content":[{"type":"thinking","thinking":[]},{"type":"text","text":"{}"}]}}]}`)
	if answer, err = chunks.client.Ask(t.Context(), cloud.AIMistral, testKey, question); err != nil || answer != "{}" {
		t.Errorf("chunks: %q, %v", answer, err)
	}
}

// What a status means is the same for both, and an answer that can't be used is a failure. No error says the key, the
// question or the answer.
func TestRefusals(t *testing.T) {
	for _, tc := range []struct {
		status int
		body   string
		want   error
	}{
		{401, `{}`, cloud.ErrAIKeyRejected}, {403, `{}`, cloud.ErrAIKeyRejected}, {402, `{}`, cloud.ErrAINoCredit}, {429, `{}`, cloud.ErrAIRateLimited},
		{400, `secret words`, cloud.ErrAIFailed}, {404, `{}`, cloud.ErrAIFailed}, {503, `{}`, cloud.ErrAIFailed},
		{200, `<html>secret words`, cloud.ErrAIFailed}, {200, `{}`, cloud.ErrAIFailed},
		{200, `{"candidates":[{"finishReason":"MAX_TOKENS","content":{"parts":[{"text":"secret words"}]}}],"choices":[{"finish_reason":"length","message":{"content":"secret words"}}]}`, cloud.ErrAIFailed},
	} {
		x := answering(t, tc.status, tc.body)
		for _, service := range []cloud.AIService{cloud.AIGoogle, cloud.AIMistral} {
			_, err := x.client.Ask(t.Context(), service, testKey, question)
			if !errors.Is(err, tc.want) {
				t.Errorf("%s, %d %s: %v, want %v", service, tc.status, tc.body, err, tc.want)
			}
			for _, private := range []string{testKey, question.Input, "secret words"} {
				if err != nil && strings.Contains(err.Error(), private) {
					t.Errorf("%s, %d: the error says %q: %v", service, tc.status, private, err)
				}
			}
		}
	}
	if _, err := answering(t, 200, `{}`).client.Ask(t.Context(), "another", testKey, question); !errors.Is(err, cloud.ErrAIFailed) {
		t.Errorf("an unknown service: %v", err)
	}
}

// An overloaded service is asked again, and only then: each pause is one more attempt, and a caller that leaves
// ends them.
func TestOverloadedServiceIsAskedAgain(t *testing.T) {
	asked, overloads := 0, 0
	service := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		asked++
		if body, _ := io.ReadAll(r.Body); !strings.Contains(string(body), question.Input) {
			t.Errorf("attempt %d without the question: %s", asked, body)
		}
		if asked <= overloads {
			w.WriteHeader(http.StatusServiceUnavailable)
			return
		}
		_, _ = io.WriteString(w, `{"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}`)
	}))
	defer service.Close()
	client := newClient(service.URL, service.URL)
	ask := func(ctx context.Context, n int) error {
		asked, overloads = 0, n
		_, err := client.Ask(ctx, cloud.AIMistral, testKey, question)
		return err
	}
	client.pauses = []time.Duration{time.Millisecond, time.Millisecond}
	if err := ask(t.Context(), 2); err != nil || asked != 3 {
		t.Errorf("overloaded twice: %v after %d attempts", err, asked)
	}
	if err := ask(t.Context(), 9); !errors.Is(err, cloud.ErrAIFailed) || asked != 3 {
		t.Errorf("always overloaded: %v after %d attempts", err, asked)
	}
	client.pauses = []time.Duration{time.Hour}
	ctx, cancel := context.WithTimeout(t.Context(), 100*time.Millisecond)
	defer cancel()
	if err := ask(ctx, 9); !errors.Is(err, cloud.ErrAIFailed) || asked != 1 {
		t.Errorf("the caller left: %v after %d attempts", err, asked)
	}
}

// The key never follows a redirect to another host.
func TestRedirectIsNotFollowed(t *testing.T) {
	reached := false
	elsewhere := httptest.NewServer(http.HandlerFunc(func(http.ResponseWriter, *http.Request) { reached = true }))
	defer elsewhere.Close()
	service := httptest.NewServer(http.RedirectHandler(elsewhere.URL, http.StatusTemporaryRedirect))
	defer service.Close()
	client := newClient(service.URL, service.URL)
	if err := client.Check(t.Context(), cloud.AIGoogle, testKey); !errors.Is(err, cloud.ErrAIFailed) || reached {
		t.Errorf("%v, reached %v", err, reached)
	}
}
