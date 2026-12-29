package github

import (
	"cmp"
	"context"
	"errors"
	"log/slog"
	"slices"
	"strings"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// Store is what the rounds ask of storage; *postgres.Store implements it.
type Store interface {
	// Changes is closed at the next change of any account.
	Changes() <-chan struct{}
	TakeGitHubTurn(ctx context.Context, hold, every time.Duration) (*cloud.GitHubTurn, error)
	NextGitHubTurn(ctx context.Context, most time.Duration) (time.Duration, error)
	KeepGitHubSecret(ctx context.Context, t *cloud.GitHubTurn, secret []byte) error
	ActivateGitHub(ctx context.Context, t *cloud.GitHubTurn, secret []byte, id int64, login string) error
	IssueLinks(ctx context.Context, t *cloud.GitHubTurn) (links []cloud.IssueLink, place bool, err error)
	SettleIssues(ctx context.Context, t *cloud.GitHubTurn, found []cloud.IssueFinding, l cloud.Limits) error
	EndGitHubTurn(ctx context.Context, t *cloud.GitHubTurn, o cloud.GitHubOutcome) error
}

const (
	// every is how old what GitHub says can get in Pallino.
	every = 5 * time.Minute
	// hold is how long a round is one process's: longer than the round can last (work).
	hold = 3 * time.Minute
	work = 2 * time.Minute
	// settle is how long the changes of a device have to end before GitHub is told.
	settle = 2 * time.Second
	// maxAsked is how many issues a round asks for one by one: the rest waits for the next one.
	maxAsked = 50
	// maxSettled is how many issues are written in one transaction, which every other write waits for.
	maxSettled = 100
)

// Config is the GitHub App of this server.
type Config struct {
	// ClientID (GITHUB_CLIENT_ID) and Slug (GITHUB_APP_SLUG, its name in github.com/apps/…) are public. Key
	// (GITHUB_TOKEN_KEY) is this server's own: it seals the tokens in the database.
	ClientID, Slug string
	Key            []byte
	// Web and API are GitHub's addresses, for the tests to give theirs.
	Web, API string
}

// Sync connects accounts to GitHub and makes their rounds.
type Sync struct {
	config Config
	store  Store
	github *client
	sealer sealer
	logger *slog.Logger
	woken  chan struct{}
}

func New(config Config, store Store, logger *slog.Logger) (*Sync, error) {
	sealer, err := newSealer(config.Key)
	if err != nil {
		return nil, err
	}
	config.Web = cmp.Or(config.Web, "https://github.com")
	config.API = cmp.Or(config.API, "https://api.github.com")
	return &Sync{config: config, store: store, github: newClient(config.ClientID, config.Web, config.API), sealer: sealer, logger: logger, woken: make(chan struct{}, 1)}, nil
}

// InstallURL is where a person chooses the repositories the GitHub App can see.
func (s *Sync) InstallURL() string {
	return s.config.Web + "/apps/" + s.config.Slug + "/installations/new"
}

// pending is what a connection keeps while the person types the code.
type pending struct {
	Device string `json:"device"`
	// Interval is how many seconds GitHub wants between one question and the next.
	Interval int `json:"interval"`
}

// Code asks GitHub for a code to connect the account: cloud.ErrGitHubUnavailable when it gives none.
func (s *Sync) Code(ctx context.Context, user string) (cloud.GitHubCode, error) {
	code, err := s.github.authorize(ctx)
	if err != nil {
		s.logger.Warn("GitHub gave no code", "error", err)
		return cloud.GitHubCode{}, cloud.ErrGitHubUnavailable
	}
	secret, err := s.sealer.seal(user, pending{Device: code.Code, Interval: max(code.Interval, 5)})
	return cloud.GitHubCode{UserCode: code.UserCode, VerificationURL: code.URL, ExpiresAt: time.Now().Add(time.Duration(code.Expires) * time.Second).UTC(), Secret: secret}, err
}

// Wake makes Run look for a round now.
func (s *Sync) Wake() {
	select {
	case s.woken <- struct{}{}:
	default:
	}
}

// Run makes the rounds, one at a time, until ctx ends: at their time, when an account asks, and when a task changes.
func (s *Sync) Run(ctx context.Context) {
	for {
		// Taken before the rounds: a change made during them starts the next ones.
		changed := s.store.Changes()
		for s.turn(ctx) {
		}
		wait, err := s.store.NextGitHubTurn(ctx, time.Hour)
		if err != nil {
			wait = every
		}
		timer := time.NewTimer(max(wait, time.Second))
		select {
		case <-ctx.Done():
			timer.Stop()
			return
		case <-timer.C:
		case <-s.woken:
		case <-changed:
			timer.Reset(settle)
			select {
			case <-ctx.Done():
				timer.Stop()
				return
			case <-timer.C:
			case <-s.woken:
			}
		}
		timer.Stop()
	}
}

// turn makes one round, if there is one to make.
func (s *Sync) turn(ctx context.Context) bool {
	t, err := s.store.TakeGitHubTurn(ctx, hold, every)
	if err != nil {
		if ctx.Err() == nil {
			s.logger.Error("GitHub rounds not read")
		}
		return false
	}
	if t == nil {
		return false
	}
	round, cancel := context.WithTimeout(ctx, work)
	out, err := s.round(round, t)
	cancel()
	switch {
	case ctx.Err() != nil:
		out = cloud.GitHubOutcome{After: time.Second} // the server is stopping: nothing is wrong
	case err != nil && !errors.Is(err, cloud.ErrConflict):
		s.logger.Warn("GitHub round failed", "error", describe(err))
	}
	// Given back even while the server stops, or nobody would make the next round until hold is over.
	end, cancel := context.WithTimeout(context.WithoutCancel(ctx), 5*time.Second)
	defer cancel()
	// ErrConflict: disconnected meanwhile, there is nothing to end.
	if err = s.store.EndGitHubTurn(end, t, out); err != nil && !errors.Is(err, cloud.ErrConflict) {
		s.logger.Error("GitHub round not ended")
		return false
	}
	return ctx.Err() == nil
}

func ended(problem string) cloud.GitHubOutcome {
	return cloud.GitHubOutcome{Ended: true, Problem: problem}
}

// round is what a turn does, and how it ends. An error is for the log: the outcome already says it.
func (s *Sync) round(ctx context.Context, t *cloud.GitHubTurn) (cloud.GitHubOutcome, error) {
	var access credentials
	var err error
	if t.State == cloud.GitHubPending {
		var out cloud.GitHubOutcome
		if access, out, err = s.connect(ctx, t); access.Access == "" {
			return out, err
		}
	} else if s.sealer.open(t.UserID, t.Secret, &access) != nil {
		return ended(cloud.GitHubSignedOut), errors.New("the tokens don't open: another GITHUB_TOKEN_KEY?")
	}
	if !access.Expires.IsZero() && time.Until(access.Expires) < work {
		access, err = s.renew(ctx, t, access)
	}
	var installed bool
	if err == nil {
		installed, err = s.sync(ctx, t, access)
	}
	if errors.Is(err, errSignedOut) {
		// Revoked, or only over before its time: a new token tells.
		if access, err = s.renew(ctx, t, access); err == nil {
			installed, err = s.sync(ctx, t, access)
		}
	}
	switch {
	case errors.Is(err, errSignedOut):
		return ended(cloud.GitHubSignedOut), nil
	case err != nil:
		return cloud.GitHubOutcome{Problem: cloud.GitHubUnreachable}, err
	}
	return cloud.GitHubOutcome{Synced: true, Installed: installed}, nil
}

// connect asks whether the person typed the code. Without credentials, out is how the turn ends.
func (s *Sync) connect(ctx context.Context, t *cloud.GitHubTurn) (got credentials, out cloud.GitHubOutcome, err error) {
	var code pending
	if t.CodeExpired || s.sealer.open(t.UserID, t.Secret, &code) != nil {
		return got, ended(cloud.GitHubCodeExpired), nil
	}
	got, err = s.github.tokens(ctx, code.Device)
	again := cloud.GitHubOutcome{After: time.Duration(code.Interval)*time.Second + time.Second}
	switch {
	case errors.Is(err, errWaiting):
		return got, again, nil
	case errors.Is(err, errSlower):
		code.Interval += 5
		again.After += 5 * time.Second
		secret, err := s.sealer.seal(t.UserID, code)
		if err == nil {
			err = stored(s.store.KeepGitHubSecret(ctx, t, secret))
		}
		return got, again, err
	case errors.Is(err, errExpired):
		return got, ended(cloud.GitHubCodeExpired), nil
	case errors.Is(err, errDenied):
		return got, ended(cloud.GitHubDenied), nil
	case err != nil:
		return credentials{}, again, err
	}
	// The code is spent: these tokens are kept before anything else can fail, who they are for included.
	if err = s.activate(ctx, t, got, 0, ""); err != nil {
		return credentials{}, ended(cloud.GitHubSignedOut), err
	}
	return got, out, nil
}

func (s *Sync) activate(ctx context.Context, t *cloud.GitHubTurn, c credentials, id int64, login string) error {
	secret, err := s.sealer.seal(t.UserID, c)
	if err == nil {
		err = stored(s.store.ActivateGitHub(ctx, t, secret, id, login))
	}
	t.GitHubID = id
	return err
}

// errStorage stands for an error of the database: its text can hold what a person wrote, and stays out of the log.
var errStorage = errors.New("the database refused")

func stored(err error) error {
	if err == nil || errors.Is(err, cloud.ErrConflict) {
		return err
	}
	return errStorage
}

// renew gets new tokens for the old ones, and keeps them at once: the old refresh token is spent.
func (s *Sync) renew(ctx context.Context, t *cloud.GitHubTurn, old credentials) (credentials, error) {
	if old.Refresh == "" {
		return old, errSignedOut
	}
	got, err := s.github.refresh(ctx, old.Refresh)
	if err != nil {
		return old, err
	}
	secret, err := s.sealer.seal(t.UserID, got)
	if err == nil {
		// Even when the round has no time left: nothing else knows these tokens.
		keep, cancel := context.WithTimeout(context.WithoutCancel(ctx), 5*time.Second)
		err = stored(s.store.KeepGitHubSecret(keep, t, secret))
		cancel()
	}
	return got, err
}

// sync brings the two sides together.
func (s *Sync) sync(ctx context.Context, t *cloud.GitHubTurn, c credentials) (installed bool, err error) {
	access := c.Access
	if t.GitHubID == 0 {
		id, login, err := s.github.me(ctx, access)
		if err == nil {
			err = s.activate(ctx, t, c, id, login)
		}
		if err != nil {
			return false, err
		}
	}
	if installed, err = s.github.installed(ctx, access); err != nil {
		return false, err
	}
	links, place, err := s.store.IssueLinks(ctx, t)
	if err != nil {
		return false, stored(err)
	}
	open, err := s.github.assigned(ctx, access, t.GitHubID)
	if err != nil {
		return false, err
	}
	// What was found before a failure is kept: GitHub was already told part of it.
	found, failure := s.compare(ctx, t, access, links, open, place)
	for part := range slices.Chunk(found, maxSettled) {
		if err = s.store.SettleIssues(ctx, t, part, cloud.DefaultLimits); err != nil {
			return false, stored(err)
		}
	}
	return installed, failure
}

// compare is what the issues, as they are now, have to say to the links. The list only gives the open ones, and can
// be a few moments behind: it is enough for a new issue and for a new title, while an issue that closed, opened again
// or changed hands is asked for by itself.
func (s *Sync) compare(ctx context.Context, t *cloud.GitHubTurn, access string, links []cloud.IssueLink, open []cloud.Issue, place bool) ([]cloud.IssueFinding, error) {
	listed, linked := map[int64]cloud.Issue{}, map[int64]bool{}
	for _, i := range open {
		listed[i.ID] = i
	}
	var found []cloud.IssueFinding
	var ask []cloud.IssueLink
	for _, l := range links {
		linked[l.IssueID] = true
		if !l.Alive {
			continue
		}
		i, ok := listed[l.IssueID]
		switch {
		case ok && !l.Closed:
			f, err := s.meet(ctx, access, l, i)
			if err != nil {
				return found, err
			}
			found = append(found, f...)
		case ok, !l.Lost && !l.Closed, l.Ahead():
			ask = append(ask, l)
		}
	}
	// Who waits for GitHub to be told comes first; the others in no order, so that no one is always left out.
	slices.SortStableFunc(ask, func(a, b cloud.IssueLink) int { return cmp.Compare(first(a), first(b)) })
	for _, l := range ask[:min(len(ask), maxAsked)] {
		i, err := s.github.find(ctx, access, t.GitHubID, l.Repo, l.Number)
		if errors.Is(err, errNoIssue) || (err == nil && i.ID != l.IssueID && linked[i.ID]) {
			found = append(found, cloud.IssueFinding{Was: l.IssueID, Lost: true})
			continue
		}
		if err != nil {
			return found, err
		}
		linked[i.ID] = true
		f, err := s.meet(ctx, access, l, i)
		if err != nil {
			return found, err
		}
		found = append(found, f...)
	}
	if place {
		for _, i := range open {
			if !linked[i.ID] {
				linked[i.ID] = true
				found = append(found, cloud.IssueFinding{Issue: i})
			}
		}
	}
	return found, nil
}

func first(l cloud.IssueLink) int {
	if l.Ahead() {
		return 0
	}
	return 1
}

// meet tells GitHub the state of the task when only the task moved, and is what the link has to learn: nothing, when
// both are as they were.
func (s *Sync) meet(ctx context.Context, access string, l cloud.IssueLink, i cloud.Issue) ([]cloud.IssueFinding, error) {
	if l.Settled(i) && !l.Ahead() {
		return nil, nil
	}
	l.Lost = false // it was found
	f := cloud.IssueFinding{Issue: i, Was: l.IssueID}
	if l.Ahead() && i.Closed == l.Closed && (i.Closed || i.Assigned) {
		switch err := s.github.setClosed(ctx, access, i, l.Done); {
		case errors.Is(err, errRefused):
			f.Refused = true
		case err != nil:
			return nil, err
		default:
			f.Issue.Closed, f.Told = l.Done, true
		}
	}
	return []cloud.IssueFinding{f}, nil
}

// describe is an error without the address it was for, which names a repository.
func describe(err error) string {
	var status statusError
	if errors.As(err, &status) {
		return status.Error()
	}
	text := err.Error()
	if at := strings.LastIndex(text, `": `); at >= 0 {
		text = text[at+3:] // net/url: Get "https://…": what happened
	}
	return text
}
