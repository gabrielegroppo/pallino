package github

import (
	"bytes"
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// What the rounds do is tested over HTTP and PostgreSQL, against a GitHub of the tests: internal/httpapi/github_test.go.

// A sealed secret opens with its key, for its account, whole; and two of the same are not alike.
func TestSeal(t *testing.T) {
	s, err := newSealer(bytes.Repeat([]byte{1}, KeySize))
	if err != nil {
		t.Fatal(err)
	}
	other, _ := newSealer(bytes.Repeat([]byte{2}, KeySize))
	secret := credentials{Access: "ghu_secret", Refresh: "ghr_secret"}
	sealed, err := s.seal("ada", secret)
	if err != nil || bytes.Contains(sealed, []byte("secret")) {
		t.Fatalf("sealed as %q, %v", sealed, err)
	}
	if again, _ := s.seal("ada", secret); bytes.Equal(again, sealed) {
		t.Error("sealed twice to the same bytes")
	}
	var got credentials
	if err = s.open("ada", sealed, &got); err != nil || got != secret {
		t.Fatalf("opened as %+v, %v", got, err)
	}
	changed := bytes.Clone(sealed)
	changed[len(changed)-1] ^= 1
	for name, err := range map[string]error{
		"another account": s.open("grace", sealed, &got), "another key": other.open("ada", sealed, &got),
		"changed": s.open("ada", changed, &got), "cut": s.open("ada", sealed[:10], &got), "nothing": s.open("ada", nil, &got),
	} {
		if err == nil {
			t.Errorf("%s: opened", name)
		}
	}
	if _, err := newSealer(make([]byte, 16)); err == nil {
		t.Error("a short key was taken")
	}
}

// answering is a client of a GitHub that answers as told, and counts what it is asked.
func answering(t *testing.T, answer http.HandlerFunc) (*client, *[]string) {
	t.Helper()
	asked := &[]string{}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		*asked = append(*asked, r.Method+" "+r.URL.Path)
		answer(w, r)
	}))
	t.Cleanup(server.Close)
	return newClient("Iv1.pallino", server.URL, server.URL), asked
}

// GitHub's answers, told apart: what is over for good, what may pass, what is about one issue.
func TestAnswers(t *testing.T) {
	issue := cloud.Issue{Repo: "ada/engine", Number: 7}
	for _, c := range []struct {
		name         string
		status       int
		header       string
		find, change error
	}{
		{"the token is over", 401, "", errSignedOut, errSignedOut},
		{"not for this person", 403, "", errNoIssue, errRefused},
		{"not there", 404, "", errNoIssue, errRefused},
		{"deleted", 410, "", errNoIssue, errRefused},
		{"not valid", 422, "", nil, errRefused},
		{"too many requests", 403, "Retry-After", nil, nil},
		{"too many requests, by status", 429, "", nil, nil},
		{"broken", 502, "", nil, nil},
	} {
		gh, _ := answering(t, func(w http.ResponseWriter, _ *http.Request) {
			if c.header != "" {
				w.Header().Set(c.header, "60")
			}
			w.WriteHeader(c.status)
		})
		_, find := gh.find(context.Background(), "ghu_x", 1, issue.Repo, issue.Number)
		change := gh.setClosed(context.Background(), "ghu_x", issue, true)
		for what, e := range map[string][2]error{"find": {find, c.find}, "change": {change, c.change}} {
			got, want := e[0], e[1]
			for _, final := range []error{errSignedOut, errNoIssue, errRefused} {
				if errors.Is(got, final) != (want == final) {
					t.Errorf("%s, %s: %v, want %v", c.name, what, got, want)
				}
			}
			if got == nil {
				t.Errorf("%s, %s: no error", c.name, what)
			}
		}
	}
	// A change GitHub took without making it.
	gh, _ := answering(t, func(w http.ResponseWriter, _ *http.Request) { _, _ = w.Write([]byte(`{"state":"open"}`)) })
	if err := gh.setClosed(context.Background(), "ghu_x", issue, true); !errors.Is(err, errRefused) {
		t.Errorf("a change that was ignored: %v", err)
	}
}

// Only reading follows an issue to its new address, and never to another host with the token.
func TestRedirects(t *testing.T) {
	stranger, strange := answering(t, func(http.ResponseWriter, *http.Request) {})
	to := ""
	gh, asked := answering(t, func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/repos/") {
			http.Redirect(w, r, to, http.StatusTemporaryRedirect)
			return
		}
		_, _ = w.Write([]byte(`{"id":1,"number":7,"title":"x","state":"closed","repository_url":"https://api.github.com/repos/ada/new"}`))
	})
	to = gh.api + "/repositories/5/issues/7"
	if i, err := gh.find(context.Background(), "ghu_x", 1, "ada/old", 7); err != nil || i.Repo != "ada/new" || !i.Closed {
		t.Fatalf("found %+v, %v", i, err)
	}
	*asked = nil
	if err := gh.setClosed(context.Background(), "ghu_x", cloud.Issue{Repo: "ada/old", Number: 7}, true); err == nil || len(*asked) != 1 {
		t.Fatalf("a change was redirected: %v, %v", *asked, err)
	}
	to = stranger.api + "/steal"
	if _, err := gh.find(context.Background(), "ghu_x", 1, "ada/old", 7); err == nil || len(*strange) != 0 {
		t.Fatalf("another host was asked %v, %v", *strange, err)
	}
}

// The log says what happened without the address, which names a repository.
func TestDescribe(t *testing.T) {
	gh := newClient("Iv1.pallino", "http://127.0.0.1:1", "http://127.0.0.1:1")
	_, err := gh.find(context.Background(), "ghu_x", 1, "ada/secret", 7)
	if text := describe(err); err == nil || strings.Contains(text, "secret") || !strings.Contains(text, "refused") {
		t.Errorf("described as %q", text)
	}
	if text := describe(statusError(502)); text != "GitHub answered 502" {
		t.Errorf("described as %q", text)
	}
}
