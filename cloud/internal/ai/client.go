// Package ai asks a question to the AI service an account chose, with the account's own key, and seals those keys.
package ai

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// Question is what the AI is asked: Instructions are the server's own, Input holds what others wrote, which the
// instructions say never to obey. The answer is one JSON object.
type Question struct {
	Instructions, Input string
	// MaxTokens bounds the answer, the model's thoughts included.
	MaxTokens int
}

// Client speaks to the services. It never logs, and no error it returns has a key, a question or an answer in it.
type Client struct {
	http     *http.Client
	services map[cloud.AIService]service
	// pauses are the waits before asking an overloaded service again, one for each new attempt.
	pauses []time.Duration
}

// service is how one service is spoken to.
type service interface {
	// check is a request that only a key the service accepts gets a 200 to, and that carries nothing of the user.
	check(key string) (method, url string, header http.Header)
	// ask is the request of a question, and its body.
	ask(key string, q Question) (url string, header http.Header, body any)
	// answer is the text of a 200 to ask; an error when it has none, or it did not end by itself.
	answer(body []byte) (string, error)
	// badKey recognizes a refused key that does not come as a 401 or 403.
	badKey(status int, body []byte) bool
}

// New is a client of the real services.
func New() *Client { return newClient(googleURL, mistralURL) }

func newClient(google, mistral string) *Client {
	return &Client{
		// A redirect would carry the key's header to another host: the services don't answer with one.
		http:     &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }},
		services: map[cloud.AIService]service{cloud.AIGoogle: googleAPI{google}, cloud.AIMistral: mistralAPI{mistral}},
		pauses:   []time.Duration{time.Second, 2 * time.Second, 4 * time.Second},
	}
}

// maxAnswer is how many bytes of a service's answer are read.
const maxAnswer = 1 << 20

// Check asks the service whether it accepts the key: nil, or one of the errors of Ask.
func (c *Client) Check(ctx context.Context, name cloud.AIService, key string) error {
	s, err := c.service(name)
	if err != nil {
		return err
	}
	method, url, header := s.check(key)
	_, err = c.do(ctx, s, method, url, header, nil)
	return err
}

// Ask returns the AI's answer to the question; an overloaded service is asked again a few times. It refuses with
// cloud.ErrAIKeyRejected, ErrAINoCredit, ErrAIRateLimited or ErrAIFailed; the caller's context bounds how long it waits.
func (c *Client) Ask(ctx context.Context, name cloud.AIService, key string, q Question) (string, error) {
	s, err := c.service(name)
	if err != nil {
		return "", err
	}
	url, header, question := s.ask(key, q)
	body, err := json.Marshal(question)
	if err != nil {
		return "", err
	}
	answer, err := c.do(ctx, s, http.MethodPost, url, header, body)
	for _, pause := range c.pauses {
		if !errors.Is(err, errOverloaded) {
			break
		}
		select {
		case <-ctx.Done():
			return "", err
		case <-time.After(pause):
		}
		answer, err = c.do(ctx, s, http.MethodPost, url, header, body)
	}
	if err != nil {
		return "", err
	}
	text, err := s.answer(answer)
	if err != nil {
		return "", fmt.Errorf("%w: %v", cloud.ErrAIFailed, err)
	}
	return text, nil
}

func (c *Client) service(name cloud.AIService) (service, error) {
	s, ok := c.services[name]
	if !ok {
		return nil, fmt.Errorf("%w: unknown service %q", cloud.ErrAIFailed, name)
	}
	return s, nil
}

func (c *Client) do(ctx context.Context, s service, method, url string, header http.Header, body []byte) ([]byte, error) {
	req, err := http.NewRequestWithContext(ctx, method, url, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header = header
	req.Header.Set("Accept", "application/json")
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	res, err := c.http.Do(req)
	if err != nil {
		return nil, fmt.Errorf("%w: %v", cloud.ErrAIFailed, err)
	}
	defer res.Body.Close()
	answer, err := io.ReadAll(io.LimitReader(res.Body, maxAnswer))
	if err != nil {
		return nil, fmt.Errorf("%w: %v", cloud.ErrAIFailed, err)
	}
	if err = refusal(s, res.StatusCode, answer); err != nil {
		return nil, err
	}
	return answer, nil
}

// refusal is what the status of an answer means, alike for every service (AiStatus.kt in the app).
func refusal(s service, status int, body []byte) error {
	switch {
	case status == http.StatusOK:
		return nil
	case status == http.StatusUnauthorized, status == http.StatusForbidden, s.badKey(status, body):
		return cloud.ErrAIKeyRejected
	case status == http.StatusPaymentRequired:
		return cloud.ErrAINoCredit
	case status == http.StatusTooManyRequests:
		return cloud.ErrAIRateLimited
	case status == http.StatusServiceUnavailable:
		return errOverloaded
	}
	return fmt.Errorf("%w: status %d", cloud.ErrAIFailed, status)
}

// errOverloaded is a 503: the free models answer it often, and for a moment.
var errOverloaded = fmt.Errorf("%w: the service is overloaded", cloud.ErrAIFailed)

var (
	errNoAnswer = errors.New("an answer without text")
	errCut      = errors.New("an answer that did not end by itself")
)
