package httpapi_test

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"slices"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/github"
	"github.com/GabrieleGroppo/pallino/cloud/internal/httpapi"
)

// ---- a GitHub of the tests

const (
	adaOnGitHub   = 1815
	otherOnGitHub = 1906
)

type issueOnGitHub struct {
	id        int64
	repo      string
	number    int
	title     string
	closed    bool
	assignees []int64
	pull      bool
	// gone: 404. moved: found at another issue.
	gone  bool
	moved *issueOnGitHub
	// readOnly: GitHub refuses to change it.
	readOnly bool
}

// gitHub is a GitHub with one person, Ada, who authorizes the App when told to. It gives tokens that only work until
// the next ones, as the real one does.
type gitHub struct {
	t      *testing.T
	server *httptest.Server
	mu     sync.Mutex
	issues []*issueOnGitHub
	// answer is what the question for the tokens gets: an error, or the tokens when it is "".
	answer    string
	installed bool
	down      bool
	codes     int
	tokens    int
	// spent: the access token given last no longer works; revoked: nor does its refresh token.
	spent, revoked bool
	life           int
	// changes are the requests that change an issue: "ada/engine#7 closed completed".
	changes []string
	// late are issues the list still has as they were before.
	late []issueOnGitHub
}

func newGitHub(t *testing.T) *gitHub {
	g := &gitHub{t: t, answer: "authorization_pending", installed: true, life: 28800}
	mux := http.NewServeMux()
	reply := func(w http.ResponseWriter, status int, v any) {
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(status)
		_ = json.NewEncoder(w).Encode(v)
	}
	login := func(w http.ResponseWriter, r *http.Request) bool {
		if g.down {
			reply(w, 502, nil)
			return false
		}
		if r.FormValue("client_id") != "Iv1.pallino" || r.Header.Get("Accept") != "application/json" {
			reply(w, 200, map[string]string{"error": "incorrect_client_credentials"})
			return false
		}
		return true
	}
	mux.HandleFunc("POST /login/device/code", func(w http.ResponseWriter, r *http.Request) {
		if login(w, r) {
			g.codes++
			reply(w, 200, map[string]any{"device_code": fmt.Sprintf("device-%d", g.codes), "user_code": fmt.Sprintf("CODE-%04d", g.codes),
				"verification_uri": "https://github.com/login/device", "expires_in": 900, "interval": 5})
		}
	})
	mux.HandleFunc("POST /login/oauth/access_token", func(w http.ResponseWriter, r *http.Request) {
		if !login(w, r) {
			return
		}
		switch r.FormValue("grant_type") {
		case "urn:ietf:params:oauth:grant-type:device_code":
			if r.FormValue("device_code") != fmt.Sprintf("device-%d", g.codes) {
				reply(w, 200, map[string]string{"error": "incorrect_device_code"})
				return
			}
			if g.answer != "" {
				reply(w, 200, map[string]string{"error": g.answer})
				return
			}
		case "refresh_token":
			if g.revoked || r.FormValue("refresh_token") != fmt.Sprintf("ghr_%d", g.tokens) {
				reply(w, 200, map[string]string{"error": "bad_refresh_token"})
				return
			}
		}
		g.tokens++
		g.spent = false
		reply(w, 200, map[string]any{"access_token": fmt.Sprintf("ghu_%d", g.tokens), "refresh_token": fmt.Sprintf("ghr_%d", g.tokens), "expires_in": g.life})
	})
	person := func(next http.HandlerFunc) http.HandlerFunc {
		return func(w http.ResponseWriter, r *http.Request) {
			switch {
			case g.down:
				reply(w, 502, nil)
			case g.spent || r.Header.Get("Authorization") != fmt.Sprintf("Bearer ghu_%d", g.tokens):
				reply(w, 401, map[string]string{"message": "Bad credentials"})
			default:
				next(w, r)
			}
		}
	}
	mux.HandleFunc("GET /user", person(func(w http.ResponseWriter, r *http.Request) {
		reply(w, 200, map[string]any{"id": adaOnGitHub, "login": "ada"})
	}))
	mux.HandleFunc("GET /user/installations", person(func(w http.ResponseWriter, r *http.Request) {
		count := 0
		if g.installed {
			count = 1
		}
		reply(w, 200, map[string]any{"total_count": count})
	}))
	mux.HandleFunc("GET /issues", person(func(w http.ResponseWriter, r *http.Request) {
		if r.FormValue("filter") != "assigned" || r.FormValue("state") != "open" || r.FormValue("per_page") != "100" {
			reply(w, 422, nil)
			return
		}
		list := []map[string]any{}
		for _, i := range g.issues {
			for _, old := range g.late {
				if old.id == i.id {
					i = &old
				}
			}
			if !i.closed && !i.gone && i.moved == nil && slices.Contains(i.assignees, adaOnGitHub) {
				list = append(list, g.json(i))
			}
		}
		page, _ := strconv.Atoi(r.FormValue("page"))
		reply(w, 200, list[min(len(list), (page-1)*100):min(len(list), page*100)])
	}))
	one := func(change bool) http.HandlerFunc {
		return person(func(w http.ResponseWriter, r *http.Request) {
			name := r.PathValue("owner") + "/" + r.PathValue("repo") + "#" + r.PathValue("number")
			at := slices.IndexFunc(g.issues, func(i *issueOnGitHub) bool { return fmt.Sprintf("%s#%d", i.repo, i.number) == name })
			if at < 0 || g.issues[at].gone {
				reply(w, 404, nil)
				return
			}
			i := g.issues[at]
			if i.moved != nil {
				http.Redirect(w, r, fmt.Sprintf("/repos/%s/issues/%d", i.moved.repo, i.moved.number), http.StatusMovedPermanently)
				return
			}
			if change {
				var in struct {
					State  string `json:"state"`
					Reason string `json:"state_reason"`
				}
				if json.NewDecoder(r.Body).Decode(&in) != nil || (in.State != "open" && in.State != "closed") {
					reply(w, 422, nil)
					return
				}
				g.changes = append(g.changes, strings.TrimSpace(name+" "+in.State+" "+in.Reason))
				if i.readOnly {
					reply(w, 403, nil)
					return
				}
				i.closed = in.State == "closed"
			}
			reply(w, 200, g.json(i))
		})
	}
	mux.HandleFunc("GET /repos/{owner}/{repo}/issues/{number}", one(false))
	mux.HandleFunc("PATCH /repos/{owner}/{repo}/issues/{number}", one(true))
	g.server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		g.mu.Lock()
		defer g.mu.Unlock()
		mux.ServeHTTP(w, r)
	}))
	t.Cleanup(g.server.Close)
	return g
}

func (g *gitHub) json(i *issueOnGitHub) map[string]any {
	assignees := []map[string]any{}
	for _, id := range i.assignees {
		assignees = append(assignees, map[string]any{"id": id, "login": "someone"})
	}
	state := "open"
	if i.closed {
		state = "closed"
	}
	out := map[string]any{"id": i.id, "number": i.number, "title": i.title, "state": state, "assignees": assignees, "body": "Private words.",
		"html_url": fmt.Sprintf("https://github.com/%s/issues/%d", i.repo, i.number), "repository_url": g.server.URL + "/repos/" + i.repo}
	if i.pull {
		out["pull_request"] = map[string]any{"url": "…"}
	}
	return out
}

// issue is a new open issue assigned to Ada.
func (g *gitHub) issue(repo string, number int, title string) *issueOnGitHub {
	i := &issueOnGitHub{id: int64(len(g.issues) + 1000), repo: repo, number: number, title: title, assignees: []int64{otherOnGitHub, adaOnGitHub}}
	g.edit(func() { g.issues = append(g.issues, i) })
	return i
}

func (g *gitHub) edit(change func()) {
	g.mu.Lock()
	defer g.mu.Unlock()
	change()
}

// told are the changes asked since the last time.
func (g *gitHub) told() string {
	g.mu.Lock()
	defer g.mu.Unlock()
	out := strings.Join(g.changes, "; ")
	g.changes = nil
	return out
}

// ---- a server connected to it

type gitHubFixture struct {
	*fixture
	github *gitHub
	sync   *github.Sync
	log    *lockedLog
	// token is Ada's session, space hers alone, key a program's that does what a device would.
	token, space, key string
}

type lockedLog struct {
	mu  sync.Mutex
	out bytes.Buffer
}

func (l *lockedLog) Write(b []byte) (int, error) {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.out.Write(b)
}

func (l *lockedLog) String() string {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.out.String()
}

type gitHubJSON struct {
	Connection *struct {
		State           string     `json:"state"`
		Problem         string     `json:"problem"`
		UserCode        string     `json:"user_code"`
		VerificationURL string     `json:"verification_url"`
		CodeExpiresAt   *time.Time `json:"code_expires_at"`
		Login           string     `json:"login"`
		SpaceID         string     `json:"space_id"`
		ProjectID       string     `json:"project_id"`
		Installed       bool       `json:"installed"`
		InstallURL      string     `json:"install_url"`
		Issues          int        `json:"issues"`
		SyncedAt        *time.Time `json:"synced_at"`
	} `json:"connection"`
}

func newGitHubFixture(t *testing.T) *gitHubFixture {
	t.Helper()
	store, quiet, log := testStore(t), slog.New(slog.NewTextHandler(io.Discard, nil)), &lockedLog{}
	fake := newGitHub(t)
	rounds, err := github.New(github.Config{ClientID: "Iv1.pallino", Slug: "pallino", Key: bytes.Repeat([]byte{7}, github.KeySize), Web: fake.server.URL, API: fake.server.URL},
		store, slog.New(slog.NewTextHandler(log, nil)))
	if err != nil {
		t.Fatal(err)
	}
	ctx, stop := context.WithCancel(context.Background())
	done := make(chan struct{})
	go func() { defer close(done); rounds.Run(ctx) }()
	t.Cleanup(func() { stop(); <-done })
	server := documented(t, httptest.NewServer(httpapi.NewWithOptions(store, quiet, httpapi.Options{PublicURL: publicURL, GitHub: rounds})))
	t.Cleanup(server.Close)
	f := &gitHubFixture{fixture: &fixture{t, store, server}, github: fake, sync: rounds, log: log}
	_, session := f.account("ada")
	f.token = session.AccessToken
	f.space = f.fixture.space(f.token, "Work").ID
	f.key = f.fixture.key(f.token, grant(f.space, "project:read,create", "task:read,create,edit,complete,reschedule,delete")).Secret
	return f
}

// connected is a fixture whose account authorized GitHub, before any issue.
func connected(t *testing.T) *gitHubFixture {
	t.Helper()
	f := newGitHubFixture(t)
	f.github.edit(func() { f.github.answer = "" })
	f.call("POST", "/v1/github", map[string]any{"space_id": f.space}, f.token, 201)
	f.turn()
	if c := f.connection(); c.Connection.State != "active" {
		t.Fatalf("not connected: %+v", c.Connection)
	}
	return f
}

func (f *gitHubFixture) connection() gitHubJSON {
	f.t.Helper()
	return parse[gitHubJSON](f.t, f.call("GET", "/v1/github", nil, f.token, 200))
}

// turn makes the next round come now, and waits for its end.
func (f *gitHubFixture) turn() {
	f.t.Helper()
	// One that is under way may not have seen what the test just changed.
	f.until("the round before", func() bool {
		var busy bool
		if err := f.store.DB.QueryRow(`WITH due AS (UPDATE github_connections SET next_at=now() WHERE claimed_until IS NULL) SELECT EXISTS(SELECT 1 FROM github_connections WHERE claimed_until IS NOT NULL)`).Scan(&busy); err != nil {
			f.t.Fatal(err)
		}
		return !busy
	})
	f.sync.Wake()
	f.until("the end of the round", func() bool {
		var over bool
		if err := f.store.DB.QueryRow(`SELECT coalesce(bool_and(state='ended' OR (claimed_until IS NULL AND next_at>now())),true) FROM github_connections`).Scan(&over); err != nil {
			f.t.Fatal(err)
		}
		return over
	})
}

func (f *gitHubFixture) until(what string, met func() bool) {
	f.t.Helper()
	for end := time.Now().Add(15 * time.Second); !met(); time.Sleep(20 * time.Millisecond) {
		if time.Now().After(end) {
			f.t.Fatalf("waited for %s; log: %s", what, f.log)
		}
	}
}

type issueTaskJSON struct {
	ID        string  `json:"id"`
	ProjectID *string `json:"project_id"`
	Title     string  `json:"title"`
	Desc      string  `json:"desc"`
	Due       *string `json:"due"`
	Done      bool    `json:"done"`
	Revision  int64   `json:"revision"`
}

// tasks are those of the space, by title.
func (f *gitHubFixture) tasks() []issueTaskJSON {
	f.t.Helper()
	list := parse[struct {
		Tasks []issueTaskJSON `json:"tasks"`
	}](f.t, f.call("GET", "/v1/agent/spaces/"+f.space+"/tasks?limit=200", nil, f.key, 200)).Tasks
	slices.SortFunc(list, func(a, b issueTaskJSON) int { return strings.Compare(a.Title, b.Title) })
	return list
}

func (f *gitHubFixture) task(id string) issueTaskJSON {
	f.t.Helper()
	return parse[issueTaskJSON](f.t, f.call("GET", "/v1/agent/tasks/"+id, nil, f.key, 200))
}

func (f *gitHubFixture) change(id string, change map[string]any) {
	f.t.Helper()
	f.call("PATCH", "/v1/agent/tasks/"+id, change, f.key, 200)
}

// follows is an issue of GitHub with its task.
func (f *gitHubFixture) follows(repo string, number int, title string) (*issueOnGitHub, string) {
	f.t.Helper()
	i := f.github.issue(repo, number, title)
	f.turn()
	for _, t := range f.tasks() {
		if t.Title == title {
			return i, t.ID
		}
	}
	f.t.Fatalf("no task for %q: %+v", title, f.tasks())
	return nil, ""
}

// ---- connecting

// An account connects by typing a code on GitHub, once, for a space it is alone in; nothing of what GitHub gives this
// server is readable in the database, in an answer or in the log.
func TestGitHubConnects(t *testing.T) {
	f := newGitHubFixture(t)
	if c := parse[struct {
		GitHub bool `json:"github"`
	}](t, f.call("GET", "/v1/capabilities", nil, "", 200)); !c.GitHub {
		t.Error("the capabilities don't say it")
	}
	if c := f.connection(); c.Connection != nil {
		t.Fatalf("connected already: %+v", c.Connection)
	}
	f.call("GET", "/v1/github", nil, "", 401)
	f.call("GET", "/v1/github", nil, f.key, 401)
	f.denied("POST", "/v1/github", map[string]any{"space_id": "work"}, f.token, 400, "invalid_input", "space_id")
	f.denied("POST", "/v1/github", map[string]any{"space_id": f.space, "project_id": newUUID()}, f.token, 400, "invalid_input", "project_id")
	f.denied("POST", "/v1/github", map[string]any{"space_id": newUUID()}, f.token, 404, "not_found", "")
	for method, path := range map[string]string{"PATCH": "/v1/github", "POST": "/v1/github/sync"} {
		f.denied(method, path, map[string]any{"space_id": f.space}, f.token, 404, "not_found", "")
	}
	f.github.edit(func() { f.github.down = true })
	f.denied("POST", "/v1/github", map[string]any{"space_id": f.space}, f.token, 503, "github_unavailable", "")
	f.github.edit(func() { f.github.down = false })
	if c := f.connection(); c.Connection != nil {
		t.Fatalf("something is left of what failed: %+v", c.Connection)
	}

	first := parse[gitHubJSON](t, f.call("POST", "/v1/github", map[string]any{"space_id": f.space}, f.token, 201)).Connection
	if first.State != "pending" || !strings.HasPrefix(first.UserCode, "CODE-") || first.VerificationURL != "https://github.com/login/device" ||
		first.CodeExpiresAt == nil || first.SpaceID != f.space || first.Login != "" || first.InstallURL != f.github.server.URL+"/apps/pallino/installations/new" {
		t.Fatalf("pending: %+v", first)
	}
	// Asked again, the code is the same one, for another place.
	project := parse[struct{ ID string }](t, f.call("POST", "/v1/agent/spaces/"+f.space+"/projects", map[string]any{"name": "Issues"}, f.key, 201)).ID
	again := parse[gitHubJSON](t, f.call("POST", "/v1/github", map[string]any{"space_id": f.space, "project_id": project}, f.token, 201)).Connection
	if again.UserCode != first.UserCode || again.ProjectID != project {
		t.Fatalf("asked again: %+v", again)
	}
	f.turn()
	if c := f.connection().Connection; c.State != "pending" || c.UserCode != first.UserCode {
		t.Fatalf("while the person types: %+v", c)
	}

	f.github.issue("ada/engine", 7, "Fix the engine")
	f.github.edit(func() { f.github.answer = "" })
	f.turn()
	c := f.connection().Connection
	if c.State != "active" || c.Login != "ada" || c.UserCode != "" || c.VerificationURL != "" || c.CodeExpiresAt != nil || !c.Installed || c.Issues != 1 || c.SyncedAt == nil || c.Problem != "" {
		t.Fatalf("connected: %+v", c)
	}
	if list := f.tasks(); len(list) != 1 || list[0].Title != "Fix the engine" || list[0].Desc != "https://github.com/ada/engine/issues/7" ||
		list[0].Done || list[0].Due != nil || list[0].ProjectID == nil || *list[0].ProjectID != project {
		t.Fatalf("the issue: %+v", list)
	}
	f.denied("POST", "/v1/github", map[string]any{"space_id": f.space}, f.token, 409, "already_connected", "")

	var secret []byte
	if err := f.store.DB.QueryRow(`SELECT secret FROM github_connections`).Scan(&secret); err != nil {
		t.Fatal(err)
	}
	if bytes.Contains(secret, []byte("gh")) || bytes.Contains(secret, []byte("access")) {
		t.Fatalf("a token is readable: %q", secret)
	}
	if log := f.log.String(); strings.Contains(log, "ghu_") || strings.Contains(log, "device-") {
		t.Fatalf("the log has a secret: %s", log)
	}

	// Disconnected, the task stays and no longer follows; connected again, it does, and is still one.
	f.call("DELETE", "/v1/github", nil, f.token, 204)
	f.call("DELETE", "/v1/github", nil, f.token, 204)
	f.change(f.tasks()[0].ID, map[string]any{"done": true})
	f.turn()
	if told := f.github.told(); told != "" || f.connection().Connection != nil {
		t.Fatalf("told GitHub %q after disconnecting", told)
	}
	f.call("POST", "/v1/github", map[string]any{"space_id": f.space}, f.token, 201)
	f.turn()
	if told := f.github.told(); told != "ada/engine#7 closed completed" || len(f.tasks()) != 1 {
		t.Fatalf("connected again: told %q, tasks %+v", told, f.tasks())
	}
}

// A connection that ends says why, and can be made again.
func TestGitHubConnectionEnds(t *testing.T) {
	f := newGitHubFixture(t)
	ask := func() {
		t.Helper()
		f.call("POST", "/v1/github", map[string]any{"space_id": f.space}, f.token, 201)
	}
	ended := func(problem string) {
		t.Helper()
		f.turn()
		if c := f.connection().Connection; c.State != "ended" || c.Problem != problem || c.UserCode != "" {
			t.Fatalf("%s: %+v", problem, c)
		}
		var kept bool
		if err := f.store.DB.QueryRow(`SELECT secret IS NOT NULL FROM github_connections`).Scan(&kept); err != nil || kept {
			t.Fatalf("%s: the secret is kept: %v %v", problem, kept, err)
		}
		f.denied("POST", "/v1/github/sync", nil, f.token, 404, "not_found", "")
	}
	f.github.edit(func() { f.github.answer = "access_denied" })
	ask()
	ended("denied")
	f.github.edit(func() { f.github.answer = "expired_token" })
	ask()
	ended("code_expired")
	// The server was off while the code ran out: GitHub has nothing to say about it.
	f.github.edit(func() { f.github.answer = "authorization_pending" })
	ask()
	if _, err := f.store.DB.Exec(`UPDATE github_connections SET code_expires_at=now()-interval '1 second'`); err != nil {
		t.Fatal(err)
	}
	ended("code_expired")
	// GitHub asks for more time between one question and the next.
	f.github.edit(func() { f.github.answer = "slow_down" })
	ask()
	f.turn()
	var wait float64
	if err := f.store.DB.QueryRow(`SELECT extract(epoch FROM next_at-now())::float8 FROM github_connections WHERE state='pending'`).Scan(&wait); err != nil || wait < 10 {
		t.Fatalf("asked again in %v s, %v", wait, err)
	}

	f.github.edit(func() { f.github.answer = "" })
	f.turn()
	if c := f.connection().Connection; c.State != "active" {
		t.Fatalf("made again: %+v", c)
	}
	// An access token that is over is replaced, and one GitHub stopped taking before its time too.
	f.github.issue("ada/engine", 1, "One")
	f.github.edit(func() { f.github.life = 60 })
	for range 3 {
		f.github.edit(func() { f.github.spent = true })
		f.turn()
	}
	if c := f.connection().Connection; c.State != "active" || c.Problem != "" || c.Issues != 1 || f.github.tokens < 4 {
		t.Fatalf("with new tokens: %+v after %d", c, f.github.tokens)
	}
	// GitHub is away for a while: nothing ends.
	f.github.edit(func() { f.github.down = true })
	f.turn()
	if c := f.connection().Connection; c.State != "active" || c.Problem != "unreachable" || c.SyncedAt == nil {
		t.Fatalf("with GitHub down: %+v", c)
	}
	f.github.edit(func() { f.github.down = false })
	f.call("POST", "/v1/github/sync", nil, f.token, 202)
	f.until("GitHub to be back", func() bool { return f.connection().Connection.Problem == "" })
	// The person took the authorization back.
	f.github.edit(func() { f.github.spent, f.github.revoked = true, true })
	ended("signed_out")
	if len(f.tasks()) != 1 {
		t.Fatal("the tasks went with the connection")
	}
}

// ---- what is synchronized: the table of docs/API.md

// What changes on GitHub.
func TestGitHubIssuesBecomeTasks(t *testing.T) {
	f := connected(t)
	f.github.issue("ada/engine", 1, "  Two\n lines ")
	f.github.edit(func() {
		f.github.issues = append(f.github.issues,
			&issueOnGitHub{id: 1, repo: "ada/engine", number: 2, title: "Of someone else", assignees: []int64{otherOnGitHub}},
			&issueOnGitHub{id: 2, repo: "ada/engine", number: 3, title: "Closed", closed: true, assignees: []int64{adaOnGitHub}},
			&issueOnGitHub{id: 3, repo: "ada/engine", number: 4, title: "A pull request", pull: true, assignees: []int64{adaOnGitHub}})
	})
	for n := range 120 {
		f.github.issue("ada/many", n+1, fmt.Sprintf("Zeta %03d", n))
	}
	f.turn()
	list := f.tasks()
	if len(list) != 121 || list[0].Title != "Two lines" || list[120].Title != "Zeta 119" {
		t.Fatalf("%d tasks, from %+v", len(list), list[0])
	}
	f.github.edit(func() {
		f.github.issues = slices.DeleteFunc(f.github.issues, func(i *issueOnGitHub) bool { return i.repo == "ada/many" })
	})

	issue, id := f.follows("ada/engine", 5, "Alpha")
	// A round with nothing new writes nothing.
	head := f.pull(f.token, 0).Revision
	f.turn()
	if now := f.pull(f.token, 0).Revision; now != head {
		t.Fatalf("a quiet round moved the head from %d to %d", head, now)
	}
	// The rest of the task is the person's.
	f.change(id, map[string]any{"due": "2026-12-31", "prio": 1, "desc": "By hand", "title": "My words"})
	f.turn()
	if now := f.task(id); now.Title != "My words" || f.github.told() != "" {
		t.Fatalf("a rename here: %+v", now)
	}
	f.github.edit(func() { issue.title = "Alpha and beta" })
	f.turn()
	if now := f.task(id); now.Title != "Alpha and beta" || now.Desc != "By hand" || now.Due == nil {
		t.Fatalf("a rename there: %+v", now)
	}
	f.github.edit(func() { issue.closed = true })
	f.turn()
	if now := f.task(id); !now.Done || now.Due == nil {
		t.Fatalf("closed there: %+v", now)
	}
	f.github.edit(func() { issue.closed = false })
	f.turn()
	if now := f.task(id); now.Done {
		t.Fatalf("open again there: %+v", now)
	}
	// A recurring task ends with its issue.
	f.change(id, map[string]any{"recurrence": map[string]any{"unit": "week", "interval": 1}})
	f.github.edit(func() { issue.closed = true })
	f.turn()
	if now := f.task(id); !now.Done {
		t.Fatalf("a recurring task whose issue was closed: %+v", now)
	}
	if told := f.github.told(); told != "" {
		t.Fatalf("GitHub was told %q of its own changes", told)
	}

	// No longer Ada's: a task nobody touched goes, one she touched stays, as her own.
	untouched, first := f.follows("ada/engine", 6, "Untouched")
	touched, second := f.follows("ada/engine", 7, "Touched")
	parent, third := f.follows("ada/engine", 8, "With a subtask")
	f.change(second, map[string]any{"due": "2026-12-31"})
	f.call("POST", "/v1/agent/spaces/"+f.space+"/tasks", map[string]any{"title": "Step", "parent_id": third}, f.key, 201)
	f.github.edit(func() {
		for _, i := range []*issueOnGitHub{untouched, touched, parent} {
			i.assignees = []int64{otherOnGitHub}
		}
	})
	f.turn()
	f.call("GET", "/v1/agent/tasks/"+first, nil, f.key, 404)
	f.task(third)
	f.change(second, map[string]any{"done": true})
	f.turn()
	if told := f.github.told(); told != "" || touched.closed {
		t.Fatalf("a task that no longer follows its issue told GitHub %q", told)
	}
	// Hers again: a new task.
	f.github.edit(func() { untouched.assignees = []int64{adaOnGitHub} })
	f.turn()
	// "Two lines" and this one: the issues of ada/many are no longer there.
	if n := f.connection().Connection.Issues; n != 2 {
		t.Fatalf("%d tasks follow an issue", n)
	}

	// Gone, or out of reach: the task stays as it is, and follows again if the issue comes back.
	lost, id := f.follows("ada/secret", 1, "Out of reach")
	f.github.edit(func() { lost.gone = true })
	f.turn()
	f.change(id, map[string]any{"done": true})
	f.turn()
	if told := f.github.told(); told != "" {
		t.Fatalf("told GitHub %q of an issue it does not show", told)
	}
	f.github.edit(func() { lost.gone = false })
	f.turn()
	f.until("GitHub to be told", func() bool { return f.github.told() == "ada/secret#1 closed completed" })

	// Moved to another repository: the same task.
	from, id := f.follows("ada/old", 1, "On the move")
	f.github.edit(func() {
		from.moved = &issueOnGitHub{id: 5000, repo: "ada/new", number: 9, title: "On the move", assignees: from.assignees}
		f.github.issues = append(f.github.issues, from.moved)
	})
	f.turn()
	count := 0
	for _, t := range f.tasks() {
		if t.Title == "On the move" {
			count++
		}
	}
	f.change(id, map[string]any{"done": true})
	f.turn()
	if told := f.github.told(); count != 1 || told != "ada/new#9 closed completed" {
		t.Fatalf("%d tasks for a moved issue, and told %q", count, told)
	}
}

// What changes in Pallino.
func TestGitHubHearsOfTasks(t *testing.T) {
	f := connected(t)
	issue, id := f.follows("ada/engine", 1, "Alpha")
	// GitHub is told on its own, without waiting for the time of a round.
	f.change(id, map[string]any{"done": true})
	f.until("GitHub to be told", func() bool { return f.github.told() == "ada/engine#1 closed completed" })
	// Its list still has the issue open for a moment: the task does not come back.
	f.github.edit(func() { late := *issue; late.closed = false; f.github.late = []issueOnGitHub{late} })
	f.turn()
	if !f.task(id).Done {
		t.Fatal("an old answer of GitHub reopened the task")
	}
	f.github.edit(func() { f.github.late = nil })
	f.change(id, map[string]any{"done": false})
	f.turn()
	if told := f.github.told(); told != "ada/engine#1 open" || issue.closed || f.task(id).Done {
		t.Fatalf("reopened here: told %q", told)
	}
	// An occurrence of a recurring task is not the end of it.
	f.change(id, map[string]any{"recurrence": map[string]any{"unit": "day", "interval": 1}})
	f.change(id, map[string]any{"done": true})
	f.turn()
	if told := f.github.told(); told != "" || f.task(id).Done {
		t.Fatalf("an occurrence told GitHub %q", told)
	}
	f.change(id, map[string]any{"recurrence": nil})

	// GitHub refuses: it is asked once, and the task stays as the person left it.
	f.github.edit(func() { issue.readOnly = true })
	f.change(id, map[string]any{"done": true})
	f.turn()
	f.turn()
	if told := f.github.told(); told != "ada/engine#1 closed completed" || !f.task(id).Done || issue.closed {
		t.Fatalf("refused: told %q, done %v", told, f.task(id).Done)
	}
	// Taken back and done again, it is asked again.
	f.change(id, map[string]any{"done": false})
	f.turn()
	f.github.edit(func() { issue.readOnly = false })
	f.change(id, map[string]any{"done": true})
	f.turn()
	if told := f.github.told(); told != "ada/engine#1 closed completed" || !issue.closed {
		t.Fatalf("asked again: told %q", told)
	}

	// Deleted here, the issue is left alone and makes no other task.
	other, id := f.follows("ada/engine", 2, "Beta")
	head := f.pull(f.token, 0).Next
	f.call("DELETE", "/v1/agent/tasks/"+id, nil, f.key, 204)
	f.turn()
	f.github.edit(func() { other.title = "Beta again" })
	f.turn()
	if list := f.tasks(); len(list) != 1 || f.github.told() != "" || other.closed {
		t.Fatalf("a deleted task: %+v", list)
	}
	// Back from a device's trash, it follows its issue again.
	gone := f.pull(f.token, head).Deleted
	if len(gone) != 1 || gone[0].ID != id {
		t.Fatalf("deleted: %+v", gone)
	}
	back := taskWire{ID: id, Space: f.space, At: time.Now(), Base: gone[0].Revision, Data: object(map[string]any{"schema": 1, "title": "Beta", "done": false})}
	if o := f.round(f.token, roundWire{Tasks: []taskWire{back}}).Outcomes[0]; o.Code != "settled" || o.Task == nil {
		t.Fatalf("back from the trash: %+v", o)
	}
	f.turn()
	if now := f.task(id); now.Title != "Beta again" {
		t.Fatalf("back from the trash: %+v", now)
	}
}

// ---- where issues go

// New issues only go to a space of the account alone; the tasks that are there already follow their issues wherever
// they are, while the account can change them.
func TestGitHubIssuesGoWhereNobodyElseIs(t *testing.T) {
	f := connected(t)
	_, first := f.follows("ada/engine", 1, "Alpha")
	home := f.fixture.space(f.token, "Home").ID
	moved := parse[gitHubJSON](t, f.call("PATCH", "/v1/github", map[string]any{"space_id": home}, f.token, 200)).Connection
	if moved.SpaceID != home || moved.ProjectID != "" || moved.State != "active" {
		t.Fatalf("moved: %+v", moved)
	}
	f.github.issue("ada/engine", 2, "At home")
	f.turn()
	if in := f.pull(f.token, 0).Tasks; len(f.tasks()) != 1 || len(in) != 2 {
		t.Fatalf("after moving: %+v", in)
	}

	_, grace := f.account("grace")
	f.join(grace.AccessToken, f.invite(f.token, home), "")
	if c := f.connection().Connection; c.SpaceID != "" || c.State != "active" {
		t.Fatalf("in a space of two: %+v", c)
	}
	f.github.issue("ada/engine", 3, "Private")
	f.turn()
	if in := f.pull(grace.AccessToken, 0).Tasks; len(in) != 1 {
		t.Fatalf("another member received an issue: %+v", in)
	}
	f.denied("PATCH", "/v1/github", map[string]any{"space_id": home}, f.token, 409, "space_shared", "")
	f.denied("PATCH", "/v1/github", map[string]any{"space_id": f.space, "project_id": newUUID()}, f.token, 400, "invalid_input", "project_id")
	f.denied("PATCH", "/v1/github", map[string]any{"space_id": newUUID()}, f.token, 404, "not_found", "")

	// The issue that waited has a place again; the first task followed its issue all along.
	f.change(first, map[string]any{"done": true})
	f.call("PATCH", "/v1/github", map[string]any{"space_id": f.space}, f.token, 200)
	f.turn()
	if told := f.github.told(); told != "ada/engine#1 closed completed" || len(f.tasks()) != 2 {
		t.Fatalf("told %q, tasks %+v", told, f.tasks())
	}
	// The space goes, with its tasks and the place.
	f.call("DELETE", "/v1/spaces/"+f.space, nil, f.token, 204)
	f.turn()
	if c := f.connection().Connection; c.SpaceID != "" || c.State != "active" || c.Issues != 1 {
		t.Fatalf("without the space: %+v", c)
	}
}

// A server without a GitHub App says so, on every route.
func TestGitHubNotConfigured(t *testing.T) {
	f := newFixture(t)
	_, session := f.account("ada")
	if c := parse[map[string]any](t, f.call("GET", "/v1/capabilities", nil, "", 200)); c["github"] != false {
		t.Errorf("github is %v", c["github"])
	}
	for _, route := range []string{"GET /v1/github", "POST /v1/github", "PATCH /v1/github", "DELETE /v1/github", "POST /v1/github/sync"} {
		method, path, _ := strings.Cut(route, " ")
		f.denied(method, path, map[string]any{"space_id": newUUID()}, session.AccessToken, 503, "disabled", "")
	}
}
