// Package github turns the GitHub issues assigned to who connected their account into tasks, and back
// (docs/API.md, "Issue di GitHub"). It is optional: without a GitHub App of its own a server does not have it.
package github

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// What GitHub can refuse. Any other error is one that may pass: no network, too many requests, GitHub itself.
var (
	// errWaiting: the person has yet to type the code. errSlower: and this server asks too often.
	errWaiting = errors.New("authorization pending")
	errSlower  = errors.New("slow down")
	errExpired = errors.New("the code expired")
	errDenied  = errors.New("access denied")
	// errSignedOut: the token no longer works.
	errSignedOut = errors.New("signed out")
	// errNoIssue: the issue is not there, or not for this person to see.
	errNoIssue = errors.New("no such issue")
	// errRefused: this person can't change the issue.
	errRefused = errors.New("change refused")
)

// client is the part of GitHub this server uses, as a person who authorized its GitHub App.
type client struct {
	id, web, api string
	http         *http.Client
}

func newClient(id, web, api string) *client {
	return &client{id: id, web: web, api: api, http: &http.Client{
		Timeout: 10 * time.Second,
		// An issue is found again after its repository changed name or place, and only read there: a change that is
		// redirected is not made (send).
		CheckRedirect: func(r *http.Request, via []*http.Request) error {
			if r.Method != http.MethodGet || via[0].Method != http.MethodGet || len(via) > 3 || r.URL.Host != via[0].URL.Host {
				return http.ErrUseLastResponse
			}
			return nil
		},
	}}
}

// credentials are what GitHub gives once authorized. A GitHub App whose tokens don't expire gives only the first.
type credentials struct {
	Access  string    `json:"access"`
	Refresh string    `json:"refresh,omitempty"`
	Expires time.Time `json:"expires,omitzero"`
}

type deviceCode struct {
	Code     string `json:"device_code"`
	UserCode string `json:"user_code"`
	URL      string `json:"verification_uri"`
	Expires  int    `json:"expires_in"`
	Interval int    `json:"interval"`
}

// authorize asks GitHub for a code the person types on its page (the device flow of OAuth, RFC 8628): nothing comes
// back to this server, so it needs no address GitHub can reach, and no secret of the App.
func (c *client) authorize(ctx context.Context) (deviceCode, error) {
	var out deviceCode
	err := c.login(ctx, "/login/device/code", url.Values{}, &out)
	if err == nil && (out.Code == "" || out.UserCode == "" || out.Expires <= 0 || !strings.HasPrefix(out.URL, "https://")) {
		err = errors.New("GitHub gave no code")
	}
	return out, err
}

func (c *client) tokens(ctx context.Context, device string) (credentials, error) {
	return c.token(ctx, url.Values{"grant_type": {"urn:ietf:params:oauth:grant-type:device_code"}, "device_code": {device}})
}

// refresh spends the refresh token: GitHub gives another with the new access token.
func (c *client) refresh(ctx context.Context, refresh string) (credentials, error) {
	return c.token(ctx, url.Values{"grant_type": {"refresh_token"}, "refresh_token": {refresh}})
}

func (c *client) token(ctx context.Context, form url.Values) (credentials, error) {
	var out struct {
		Access  string `json:"access_token"`
		Refresh string `json:"refresh_token"`
		Expires int    `json:"expires_in"`
	}
	if err := c.login(ctx, "/login/oauth/access_token", form, &out); err != nil {
		return credentials{}, err
	}
	if out.Access == "" {
		return credentials{}, errors.New("GitHub gave no token")
	}
	got := credentials{Access: out.Access, Refresh: out.Refresh}
	if out.Expires > 0 {
		got.Expires = time.Now().Add(time.Duration(out.Expires) * time.Second).UTC()
	}
	return got, nil
}

// login posts to github.com, where a refusal is a 200 with an error in it.
func (c *client) login(ctx context.Context, path string, form url.Values, out any) error {
	form.Set("client_id", c.id)
	r, err := http.NewRequestWithContext(ctx, http.MethodPost, c.web+path, strings.NewReader(form.Encode()))
	if err != nil {
		return err
	}
	r.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	r.Header.Set("Accept", "application/json")
	body, status, _, err := c.do(r)
	if err != nil {
		return err
	}
	var refusal struct {
		Error string `json:"error"`
	}
	_ = json.Unmarshal(body, &refusal) // a body that is not JSON is found below, or has another status
	switch refusal.Error {
	case "":
	case "authorization_pending":
		return errWaiting
	case "slow_down":
		return errSlower
	case "expired_token", "incorrect_device_code":
		return errExpired
	case "access_denied":
		return errDenied
	case "bad_refresh_token":
		return errSignedOut
	default:
		// How the GitHub App is set up: device_flow_disabled, incorrect_client_credentials… GitHub's own words, for
		// the log.
		return fmt.Errorf("GitHub refused: %.60q", refusal.Error)
	}
	if status != http.StatusOK {
		return fmt.Errorf("GitHub answered %d", status)
	}
	return json.Unmarshal(body, out)
}

// maxAnswer is more than a page of 100 issues with the longest text each can have on average.
const maxAnswer = 16 << 20

func (c *client) do(r *http.Request) (body []byte, status int, header http.Header, err error) {
	r.Header.Set("User-Agent", "pallino-cloud")
	res, err := c.http.Do(r)
	if err != nil {
		return nil, 0, nil, err
	}
	defer res.Body.Close()
	body, err = io.ReadAll(io.LimitReader(res.Body, maxAnswer+1))
	if err == nil && len(body) > maxAnswer {
		err = errors.New("GitHub's answer is too long")
	}
	return body, res.StatusCode, res.Header, err
}

// send is a request to the API as the person, its 2xx answer read into out.
func (c *client) send(ctx context.Context, access, method, path string, in, out any) error {
	var sent io.Reader
	if in != nil {
		b, err := json.Marshal(in)
		if err != nil {
			return err
		}
		sent = bytes.NewReader(b)
	}
	r, err := http.NewRequestWithContext(ctx, method, c.api+path, sent)
	if err != nil {
		return err
	}
	r.Header.Set("Authorization", "Bearer "+access)
	r.Header.Set("Accept", "application/vnd.github+json")
	r.Header.Set("X-GitHub-Api-Version", "2026-03-10")
	if in != nil {
		r.Header.Set("Content-Type", "application/json")
	}
	body, status, header, err := c.do(r)
	if err != nil {
		return err
	}
	switch {
	case status/100 == 2:
		if out == nil {
			return nil
		}
		return json.Unmarshal(body, out)
	case status == http.StatusUnauthorized:
		return errSignedOut
	case status == http.StatusForbidden && (header.Get("Retry-After") != "" || header.Get("X-RateLimit-Remaining") == "0"):
		return errors.New("GitHub asks to wait")
	}
	return statusError(status)
}

type statusError int

func (e statusError) Error() string { return fmt.Sprintf("GitHub answered %d", int(e)) }

func (c *client) me(ctx context.Context, access string) (id int64, login string, err error) {
	var out struct {
		ID    int64  `json:"id"`
		Login string `json:"login"`
	}
	err = c.send(ctx, access, http.MethodGet, "/user", nil, &out)
	if err == nil && (out.ID == 0 || out.Login == "") {
		err = errors.New("GitHub did not say who this is")
	}
	return out.ID, out.Login, err
}

// installed reports whether the GitHub App is installed on an account this person can reach.
func (c *client) installed(ctx context.Context, access string) (bool, error) {
	var out struct {
		Total int `json:"total_count"`
	}
	err := c.send(ctx, access, http.MethodGet, "/user/installations?per_page=1", nil, &out)
	return out.Total > 0, err
}

type issueJSON struct {
	ID         int64  `json:"id"`
	Number     int    `json:"number"`
	Title      string `json:"title"`
	State      string `json:"state"`
	URL        string `json:"html_url"`
	Repository string `json:"repository_url"`
	Assignees  []struct {
		ID int64 `json:"id"`
	} `json:"assignees"`
	PullRequest *struct{} `json:"pull_request"`
}

var repoPattern = regexp.MustCompile(`/repos/([A-Za-z0-9._-]+/[A-Za-z0-9._-]+)$`)

// issue is i for the person with that ID; false for what is not an issue this server can go back to.
func (i issueJSON) issue(person int64) (cloud.Issue, bool) {
	repo := repoPattern.FindStringSubmatch(i.Repository)
	if i.ID == 0 || i.Number <= 0 || i.PullRequest != nil || repo == nil {
		return cloud.Issue{}, false
	}
	out := cloud.Issue{ID: i.ID, Repo: repo[1], Number: i.Number, Title: i.Title, URL: i.URL, Closed: i.State != "open"}
	for _, a := range i.Assignees {
		out.Assigned = out.Assigned || a.ID == person
	}
	return out, true
}

// maxPages of 100 issues each: more open issues than that are not read (docs/API.md).
const maxPages = 10

// assigned are the open issues assigned to the person, in every repository both they and the GitHub App can see.
func (c *client) assigned(ctx context.Context, access string, person int64) ([]cloud.Issue, error) {
	var out []cloud.Issue
	for page := 1; page <= maxPages; page++ {
		var list []issueJSON
		if err := c.send(ctx, access, http.MethodGet, fmt.Sprintf("/issues?filter=assigned&state=open&sort=created&direction=desc&per_page=100&page=%d", page), nil, &list); err != nil {
			return nil, err
		}
		for _, i := range list {
			if issue, ok := i.issue(person); ok && issue.Assigned && !issue.Closed {
				out = append(out, issue)
			}
		}
		if len(list) < 100 {
			break
		}
	}
	return out, nil
}

// find is one issue as it is now, wherever it is now.
func (c *client) find(ctx context.Context, access string, person int64, repo string, number int) (cloud.Issue, error) {
	var out issueJSON
	err := c.send(ctx, access, http.MethodGet, fmt.Sprintf("/repos/%s/issues/%d", repo, number), nil, &out)
	switch err {
	case statusError(http.StatusNotFound), statusError(http.StatusGone), statusError(http.StatusForbidden), statusError(http.StatusUnavailableForLegalReasons):
		return cloud.Issue{}, errNoIssue
	}
	if err != nil {
		return cloud.Issue{}, err
	}
	issue, ok := out.issue(person)
	if !ok {
		return cloud.Issue{}, errNoIssue
	}
	return issue, nil
}

// setClosed closes an issue as completed, or opens it again, in the person's name.
func (c *client) setClosed(ctx context.Context, access string, i cloud.Issue, closed bool) error {
	change := map[string]string{"state": "open"}
	if closed {
		change = map[string]string{"state": "closed", "state_reason": "completed"}
	}
	var out struct {
		State string `json:"state"`
	}
	err := c.send(ctx, access, http.MethodPatch, fmt.Sprintf("/repos/%s/issues/%d", i.Repo, i.Number), change, &out)
	switch err {
	case statusError(http.StatusForbidden), statusError(http.StatusNotFound), statusError(http.StatusGone), statusError(http.StatusUnprocessableEntity), statusError(http.StatusUnavailableForLegalReasons):
		return errRefused
	}
	// GitHub ignores what a person may not change instead of refusing it.
	if err == nil && (out.State != "open") != closed {
		return errRefused
	}
	return err
}
