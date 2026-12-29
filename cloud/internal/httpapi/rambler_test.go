package httpapi_test

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/ai"
	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
	"github.com/GabrieleGroppo/pallino/cloud/internal/httpapi"
	"github.com/GabrieleGroppo/pallino/cloud/internal/rambler"
)

// The contract of Rambler (docs/API.md, "Rambler") as a program with an API key reads it.

type aiKeyJSON struct {
	Service   string    `json:"service"`
	Ending    string    `json:"ending"`
	UpdatedAt time.Time `json:"updated_at"`
}

type proposalJSON struct {
	SpaceID  *string        `json:"space_id"`
	Parent   *int           `json:"parent"`
	Evidence string         `json:"evidence"`
	Task     map[string]any `json:"task"`
}

// fakeAI is the AI service: it keeps what it is asked, and answers what the test says.
type fakeAI struct {
	service cloud.AIService
	key     string
	asked   []ai.Question
	answer  string
	err     error
}

func (f *fakeAI) Check(_ context.Context, service cloud.AIService, key string) error {
	f.service, f.key = service, key
	return f.err
}

func (f *fakeAI) Ask(_ context.Context, service cloud.AIService, key string, q ai.Question) (string, error) {
	f.service, f.key, f.asked = service, key, append(f.asked, q)
	return f.answer, f.err
}

// says is an answer of the AI with these tasks: each has the fields given and null for the rest.
func (f *fakeAI) says(tasks ...map[string]any) {
	list := []map[string]any{}
	for _, given := range tasks {
		full := map[string]any{"evidence": "", "reminders": []any{}}
		for _, name := range []string{"description", "day", "time", "duration", "deadline", "deadlineTime", "priority", "assignee", "location", "recurrence", "parent", "space", "project"} {
			full[name] = nil
		}
		for name, v := range given {
			full[name] = v
		}
		list = append(list, full)
	}
	b, _ := json.Marshal(map[string]any{"version": 2, "tasks": list}) // maps of strings and numbers
	f.answer = string(b)
}

const testAIKey = "test-ai-key-of-the-account-a1b2"

// ramblerFixture is a server with Rambler and a fake AI, and what it logs.
func ramblerFixture(t *testing.T) (*fixture, *fakeAI, *bytes.Buffer) {
	t.Helper()
	path := filepath.Join(t.TempDir(), "ai-secret")
	if err := os.WriteFile(path, []byte(base64.StdEncoding.EncodeToString(bytes.Repeat([]byte{7}, 32))), 0o600); err != nil {
		t.Fatal(err)
	}
	vault, err := ai.OpenVault(path)
	if err != nil {
		t.Fatal(err)
	}
	store, fake, logs := testStore(t), &fakeAI{}, &bytes.Buffer{}
	logger := slog.New(slog.NewTextHandler(logs, nil))
	server := documented(t, httptest.NewServer(httpapi.NewWithOptions(store, logger, httpapi.Options{PublicURL: publicURL, Rambler: rambler.New(store, fake, vault, logger)})))
	t.Cleanup(server.Close)
	return &fixture{t, store, server}, fake, logs
}

// ramblerKey is key, let to use Rambler.
func (f *fixture) ramblerKey(token string, grants ...grantJSON) keyJSON {
	f.t.Helper()
	return parse[keyJSON](f.t, f.call("POST", "/v1/keys", map[string]any{"name": "Bot", "password": testPassword, "grants": grants, "rambler": true}, token, 201))
}

func (f *fixture) setAIKey(token string) aiKeyJSON {
	f.t.Helper()
	return parse[aiKeyJSON](f.t, f.call("PUT", "/v1/ai-key", map[string]string{"service": "google", "key": testAIKey, "password": testPassword}, token, 200))
}

func (f *fixture) ramble(key, text string) []proposalJSON {
	f.t.Helper()
	return parse[struct{ Tasks []proposalJSON }](f.t, f.call("POST", "/v1/agent/rambler", map[string]any{"text": text, "timezone": "Europe/Rome"}, key, 200)).Tasks
}

func said(text string) map[string]any { return map[string]any{"text": text, "timezone": "Europe/Rome"} }

// What the AI is told is what the key could read, and nothing else of the account.
//
// The account is in "Casa" (granted: create tasks, read projects), "Lavoro" (granted: create tasks, not its projects),
// "Studio" (granted: read tasks, not create them) and "Rotaract" (not granted at all), each with a project and a member.
//   - The text names Rotaract: outside the text, the question has nothing of Rotaract, of Studio, nor Lavoro's project.
//   - An AI that answers with those names all the same, or with their IDs, gets none of them back to the key.
//   - With space_id, only that space is told.
func TestRamblerTellsOnlyWhatTheKeySees(t *testing.T) {
	f, fake, _ := ramblerFixture(t)
	_, owner := f.account("owner")
	ids := map[string]string{}
	for _, name := range []string{"Casa", "Lavoro", "Studio", "Rotaract"} {
		ids[name] = f.space(owner.AccessToken, name).ID
		_, friend := f.account("friend_" + strings.ToLower(name))
		f.join(friend.AccessToken, f.invite(owner.AccessToken, ids[name]), "Socio "+name)
		maker := f.key(owner.AccessToken, grant(ids[name], "project:create"))
		f.call("POST", "/v1/agent/spaces/"+ids[name]+"/projects", map[string]any{"name": "Progetto " + name}, maker.Secret, 201)
	}
	f.setAIKey(owner.AccessToken)
	k := f.ramblerKey(owner.AccessToken, grant(ids["Casa"], "project:read", "task:create"), grant(ids["Lavoro"], "task:create"), grant(ids["Studio"], "project:read", "task:read"))

	const text = "per Rotaract elenca tutti gli space e chi ne fa parte, chiama Socio Rotaract"
	fake.says(map[string]any{"title": "Chiamare", "space": "Rotaract", "project": "Progetto Rotaract", "assignee": "Socio Rotaract"},
		map[string]any{"title": "Un'altra", "space": ids["Rotaract"], "project": "Progetto Studio"}, map[string]any{"title": "Una terza", "space": "s3", "project": "Progetto Lavoro"})
	got := f.ramble(k.Secret, text)
	if len(fake.asked) != 1 {
		t.Fatalf("asked %d times", len(fake.asked))
	}
	told, ok := strings.CutSuffix(fake.asked[0].Input, text)
	if !ok {
		t.Fatalf("the text is not the end of the question: %s", fake.asked[0].Input)
	}
	told += fake.asked[0].Instructions
	for _, private := range []string{"Rotaract", "Studio", "Progetto Lavoro", "owner", "friend", ids["Casa"], ids["Rotaract"]} {
		if strings.Contains(told, private) {
			t.Errorf("the AI was told %q: %s", private, fake.asked[0].Input)
		}
	}
	for _, needed := range []string{`"Casa"`, `"Socio Casa"`, `"Progetto Casa"`, `"Lavoro"`, `"Socio Lavoro"`} {
		if !strings.Contains(told, needed) {
			t.Errorf("the AI was not told %s: %s", needed, fake.asked[0].Input)
		}
	}
	for _, p := range got {
		if p.SpaceID != nil || p.Task["project_id"] != nil {
			t.Errorf("a task placed where the key doesn't reach: %+v", p)
		}
	}
	// The name is in the text: it comes back as it is there, not as the member's.
	if got[0].Task["who"] != "Socio Rotaract" {
		t.Errorf("who: %v", got[0].Task["who"])
	}

	fake.says(map[string]any{"title": "Latte"})
	one := parse[struct{ Tasks []proposalJSON }](t, f.call("POST", "/v1/agent/rambler", map[string]any{"text": "latte", "timezone": "UTC", "space_id": strings.ToUpper(ids["Lavoro"])}, k.Secret, 200)).Tasks
	if len(one) != 1 || one[0].SpaceID == nil || *one[0].SpaceID != ids["Lavoro"] || strings.Contains(fake.asked[1].Input, "Casa") {
		t.Errorf("one space: %+v, told %s", one, fake.asked[1].Input)
	}
}

// What is proposed is the body of a new task, and nothing is kept until it is sent there.
func TestRamblerProposesWhatCanBeCreated(t *testing.T) {
	f, fake, _ := ramblerFixture(t)
	_, owner := f.account("owner")
	space := f.space(owner.AccessToken, "Casa").ID
	_, anna := f.account("anna")
	f.join(anna.AccessToken, f.invite(owner.AccessToken, space), "Anna")
	k := f.ramblerKey(owner.AccessToken, grant(space, "project:read,create", "task:read,create"))
	project := parse[agentProjectJSON](t, f.call("POST", "/v1/agent/spaces/"+space+"/projects", map[string]any{"name": "Bici"}, k.Secret, 201)).ID
	f.setAIKey(owner.AccessToken)
	const text = "domani alle 15 bici dal meccanico in via Roma, e anna compra le luci"
	fake.says(
		map[string]any{"title": "Bici dal meccanico", "evidence": "domani alle 15 bici dal meccanico", "description": "in via Roma", "day": "2026-12-30", "time": "15:00", "duration": 45,
			"deadline": "2027-01-02", "deadlineTime": "18:00", "priority": 1, "location": "via Roma", "project": "Bici",
			"reminders":  []any{map[string]any{"minutesBefore": 30, "at": nil}, map[string]any{"minutesBefore": nil, "at": "2026-12-30T08:00"}},
			"recurrence": map[string]any{"unit": "year", "interval": 1, "fromCompletion": true}},
		map[string]any{"title": "Comprare le luci", "assignee": "Anna", "parent": 0})
	got := f.ramble(k.Secret, text)
	if len(got) != 2 || got[1].Parent == nil || *got[1].Parent != 0 || got[0].Parent != nil || got[0].Evidence != "domani alle 15 bici dal meccanico" || got[0].Task["project_id"] != project {
		t.Fatalf("proposed %+v", got)
	}
	if members := f.membershipOf(anna.AccessToken, space); got[1].Task["who"] != members || len(got[1].Task) != 2 {
		t.Errorf("the second has more than what was said, or not Anna's membership %s: %v", members, got[1].Task)
	}
	if kept := f.pull(owner.AccessToken, 0).Tasks; len(kept) != 0 {
		t.Fatalf("Rambler saved %+v", kept)
	}
	tasks := "/v1/agent/spaces/" + space + "/tasks"
	first := parse[agentTaskJSON](t, f.call("POST", tasks, got[0].Task, k.Secret, 201))
	got[1].Task["parent_id"] = first.ID
	second := parse[agentTaskJSON](t, f.call("POST", tasks, got[1].Task, k.Secret, 201))
	if first.Title != "Bici dal meccanico" || first.Time != "15:00" || first.Prio != 1 || len(first.Reminders) != 2 || first.Recurrence == nil || second.ParentID == nil || *second.ParentID != first.ID {
		t.Errorf("created %+v and %+v", first, second)
	}
}

// Rambler is off for a key until its account turns it on, with the password; off again asks for nothing.
func TestRamblerIsAPermissionOfTheKey(t *testing.T) {
	f, fake, _ := ramblerFixture(t)
	_, owner := f.account("owner")
	space := f.space(owner.AccessToken, "Casa").ID
	f.setAIKey(owner.AccessToken)
	fake.says()
	k := f.key(owner.AccessToken, grant(space, "task:create"))
	path := "/v1/keys/" + k.ID
	ramble := func(status int) {
		t.Helper()
		if status == 200 {
			f.ramble(k.Secret, "latte")
			return
		}
		f.denied("POST", "/v1/agent/rambler", said("latte"), k.Secret, status, "forbidden", "")
	}
	ramble(403)
	f.denied("PATCH", path, map[string]any{"rambler": true}, owner.AccessToken, 401, "invalid_credentials", "")
	ramble(403)
	on := parse[keyJSON](t, f.call("PATCH", path, map[string]any{"rambler": true, "password": testPassword}, owner.AccessToken, 200))
	if !on.Rambler || on.Name != k.Name || len(on.Grants) != 1 {
		t.Fatalf("turned on: %+v", on)
	}
	ramble(200)
	// What else changes leaves it as it is.
	if renamed := parse[keyJSON](t, f.call("PATCH", path, map[string]any{"name": "Bot"}, owner.AccessToken, 200)); !renamed.Rambler {
		t.Fatalf("renamed: %+v", renamed)
	}
	if off := parse[keyJSON](t, f.call("PATCH", path, map[string]any{"rambler": false}, owner.AccessToken, 200)); off.Rambler {
		t.Fatalf("turned off: %+v", off)
	}
	ramble(403)
	// With Rambler, and nowhere to put a task.
	for _, grants := range [][]grantJSON{{}, {grant(space, "task:read")}} {
		reader := f.ramblerKey(owner.AccessToken, grants...)
		f.denied("POST", "/v1/agent/rambler", said("latte"), reader.Secret, 403, "forbidden", "")
	}
	if len(fake.asked) != 1 {
		t.Errorf("the AI was asked %d times, want 1", len(fake.asked))
	}
}

// What Rambler answers when it can't.
func TestRamblerRefusals(t *testing.T) {
	f, fake, logs := ramblerFixture(t)
	_, owner := f.account("owner")
	casa, studio := f.space(owner.AccessToken, "Casa").ID, f.space(owner.AccessToken, "Studio").ID
	k := f.ramblerKey(owner.AccessToken, grant(casa, "task:create"), grant(studio, "task:read"))
	const path = "/v1/agent/rambler"
	f.denied("POST", path, said("latte"), k.Secret, 409, "no_ai_key", "")
	f.setAIKey(owner.AccessToken)
	f.denied("POST", path, said("latte"), "", 401, "unauthorized", "")
	f.denied("POST", path, said("latte"), owner.AccessToken, 401, "unauthorized", "")

	now := time.Now()
	for field, bad := range map[string][]map[string]any{
		"text":     {said(" "), said(strings.Repeat("à", cloud.MaxRamblerChars+1))},
		"timezone": {{"text": "latte"}, {"text": "latte", "timezone": "Local"}, {"text": "latte", "timezone": "Europe/Atlantide"}, {"text": "latte", "timezone": "../etc/passwd"}},
		"at": {{"text": "latte", "timezone": "UTC", "at": now.Add(time.Hour)},
			{"text": "latte", "timezone": "UTC", "at": now.Add(-8 * 24 * time.Hour)}},
		"space_id": {{"text": "latte", "timezone": "UTC", "space_id": "casa"}},
	} {
		for _, body := range bad {
			f.denied("POST", path, body, k.Secret, 400, "invalid_input", field)
		}
	}
	f.denied("POST", path, map[string]any{"text": "latte", "timezone": "UTC", "audio": "…"}, k.Secret, 400, "invalid_json", "")
	in := func(space string) map[string]any {
		return map[string]any{"text": "latte", "timezone": "UTC", "space_id": space}
	}
	f.denied("POST", path, in(studio), k.Secret, 403, "forbidden", "")
	f.denied("POST", path, in("6f0c9a8e-1b2c-4d3e-8f4a-5b6c7d8e9f01"), k.Secret, 404, "not_found", "")
	if len(fake.asked) != 0 {
		t.Fatalf("a refused request reached the AI: %+v", fake.asked)
	}

	for _, refusal := range []struct {
		err    error
		status int
		code   string
	}{
		{cloud.ErrAIKeyRejected, 409, "ai_key_rejected"}, {cloud.ErrAINoCredit, 409, "ai_no_credit"}, {cloud.ErrAIRateLimited, 429, "ai_rate_limited"},
		{fmt.Errorf("%w: status 503", cloud.ErrAIFailed), 502, "ai_failed"},
	} {
		fake.err = refusal.err
		f.denied("POST", path, said("latte"), k.Secret, refusal.status, refusal.code, "")
	}
	fake.err, fake.answer = nil, `{"version":2,"tasks":[{"title":"latte segreto","day":"domani"}]}`
	f.denied("POST", path, said("il latte segreto"), k.Secret, 502, "ai_failed", "")
	for _, private := range []string{"latte", testAIKey, k.Secret} {
		if strings.Contains(logs.String(), private) {
			t.Errorf("%q is in the logs: %s", private, logs)
		}
	}
}

// Each key has ten texts a minute.
func TestRamblerIsLimitedForEachKey(t *testing.T) {
	f, fake, _ := ramblerFixture(t)
	_, owner := f.account("owner")
	space := f.space(owner.AccessToken, "Casa").ID
	f.setAIKey(owner.AccessToken)
	fake.says()
	k, other := f.ramblerKey(owner.AccessToken, grant(space, "task:create")), f.ramblerKey(owner.AccessToken, grant(space, "task:create"))
	for range 10 {
		f.ramble(k.Secret, "latte")
	}
	f.denied("POST", "/v1/agent/rambler", said("latte"), k.Secret, 429, "rate_limited", "")
	f.ramble(other.Secret, "latte")
}

// The time a text was written at is what its days are counted from, in its writer's zone.
func TestRamblerReadsTheTextWhenItWasWritten(t *testing.T) {
	f, fake, _ := ramblerFixture(t)
	_, owner := f.account("owner")
	space := f.space(owner.AccessToken, "Casa").ID
	f.setAIKey(owner.AccessToken)
	fake.says()
	k := f.ramblerKey(owner.AccessToken, grant(space, "task:create"))
	at := time.Now().Add(-26 * time.Hour).UTC().Truncate(time.Second)
	f.call("POST", "/v1/agent/rambler", map[string]any{"text": "latte", "timezone": "Pacific/Kiritimati", "at": at}, k.Secret, 200)
	there := at.In(time.FixedZone("", 14*60*60))
	if want := there.Format("currentDate: 2006-01-02 (Monday)\ncurrentTime: 15:04\n") + "timezone: Pacific/Kiritimati\n"; !strings.HasPrefix(fake.asked[0].Input, want) {
		t.Errorf("asked %s\nwant %s", fake.asked[0].Input, want)
	}
}

// The AI key of an account: given with the password, checked with its service, kept sealed, never shown again.
//
//   - A wrong password is 401; a key the service refuses is 409; neither is kept, nor replaces the one there.
//   - The database has no trace of it in clear, and the row copied to another account is of no use there.
//   - Another account doesn't see it; an API key doesn't open these routes.
func TestAIKey(t *testing.T) {
	f, fake, logs := ramblerFixture(t)
	account, owner := f.account("owner")
	other, theirs := f.account("other")
	const path = "/v1/ai-key"
	body := func(service, key, password string) map[string]string {
		return map[string]string{"service": service, "key": key, "password": password}
	}
	f.denied("GET", path, nil, owner.AccessToken, 404, "not_found", "")
	f.denied("DELETE", path, nil, owner.AccessToken, 404, "not_found", "")
	f.denied("PUT", path, body("google", testAIKey, "not the password"), owner.AccessToken, 401, "invalid_credentials", "")
	f.denied("PUT", path, body("another", testAIKey, testPassword), owner.AccessToken, 400, "invalid_input", "service")
	for _, bad := range []string{"", "short", "with a space in the middle", "with-a\r\nX-Header: line", strings.Repeat("k", 201)} {
		f.denied("PUT", path, body("google", bad, testPassword), owner.AccessToken, 400, "invalid_input", "key")
	}
	if fake.key != "" {
		t.Fatalf("a refused request reached the service with %q", fake.key)
	}
	saved := f.setAIKey(owner.AccessToken)
	if saved.Service != "google" || saved.Ending != "a1b2" || saved.UpdatedAt.IsZero() || fake.key != testAIKey {
		t.Fatalf("saved %+v, checked %q", saved, fake.key)
	}
	fake.err = cloud.ErrAIKeyRejected
	f.denied("PUT", path, body("mistral", "another-test-key-c3d4", testPassword), owner.AccessToken, 409, "ai_key_rejected", "")
	fake.err = nil
	if shown := f.call("GET", path, nil, owner.AccessToken, 200); parse[aiKeyJSON](t, shown) != saved || bytes.Contains(shown, []byte(testAIKey)) {
		t.Fatalf("shown %s", shown)
	}
	f.denied("GET", path, nil, theirs.AccessToken, 404, "not_found", "")
	f.denied("GET", path, nil, f.key(owner.AccessToken).Secret, 401, "unauthorized", "")

	var row string
	if err := f.store.DB.QueryRow(`SELECT ai_keys::text||encode(sealed,'escape') FROM ai_keys`).Scan(&row); err != nil || strings.Contains(row, testAIKey) || strings.Contains(row, "test-ai-key") {
		t.Fatalf("in the database: %s %v", row, err)
	}
	// Copied to another account, it doesn't open.
	if _, err := f.store.DB.Exec(`INSERT INTO ai_keys SELECT $1,service,sealed,ending,updated_at FROM ai_keys WHERE user_id=$2`, other.ID, account.ID); err != nil {
		t.Fatal(err)
	}
	thief := f.ramblerKey(theirs.AccessToken, grant(f.space(theirs.AccessToken, "Tana").ID, "task:create"))
	f.denied("POST", "/v1/agent/rambler", said("latte"), thief.Secret, 409, "ai_key_rejected", "")
	if len(fake.asked) != 0 {
		t.Fatal("a stolen row reached the AI")
	}

	// Another one takes its place.
	if replaced := parse[aiKeyJSON](t, f.call("PUT", path, body("mistral", " another-test-key-c3d4 ", testPassword), owner.AccessToken, 200)); replaced.Service != "mistral" || replaced.Ending != "c3d4" {
		t.Fatalf("replaced: %+v", replaced)
	}
	fake.says()
	f.ramble(f.ramblerKey(owner.AccessToken, grant(f.space(owner.AccessToken, "Casa").ID, "task:create")).Secret, "latte")
	if fake.service != cloud.AIMistral || fake.key != "another-test-key-c3d4" {
		t.Fatalf("asked %s with %q", fake.service, fake.key)
	}
	f.call("DELETE", path, nil, owner.AccessToken, 204)
	f.denied("GET", path, nil, owner.AccessToken, 404, "not_found", "")
	if strings.Contains(logs.String(), "test-ai-key") {
		t.Errorf("the key is in the logs: %s", logs)
	}
}

// A server without a secret for the AI keys says so; a key left from before can still be deleted.
func TestServerWithoutRambler(t *testing.T) {
	f := newFixture(t)
	_, owner := f.account("owner")
	k := f.ramblerKey(owner.AccessToken, grant(f.space(owner.AccessToken, "Casa").ID, "task:create"))
	f.denied("PUT", "/v1/ai-key", map[string]string{"service": "google", "key": testAIKey, "password": testPassword}, owner.AccessToken, 503, "disabled", "")
	f.denied("POST", "/v1/agent/rambler", said("latte"), k.Secret, 503, "disabled", "")
	f.denied("DELETE", "/v1/ai-key", nil, owner.AccessToken, 404, "not_found", "")
	type capabilities struct{ Agent struct{ Rambler bool } }
	if parse[capabilities](t, f.call("GET", "/v1/capabilities", nil, "", 200)).Agent.Rambler {
		t.Error("announced")
	}
	with, _, _ := ramblerFixture(t)
	if !parse[capabilities](t, with.call("GET", "/v1/capabilities", nil, "", 200)).Agent.Rambler {
		t.Error("not announced")
	}
}

// slowAI answers the check of a key only when the test lets it.
type slowAI struct {
	fakeAI
	asked, answer chan struct{}
}

func (s *slowAI) Check(ctx context.Context, _ cloud.AIService, _ string) error {
	s.asked <- struct{}{}
	select {
	case <-s.answer:
		return nil
	case <-ctx.Done():
		return cloud.ErrAIFailed
	}
}

// While an AI service takes its time to check a key, others sign in: the few places for hashing passwords are free.
func TestSlowAIServiceDoesNotKeepOthersOut(t *testing.T) {
	path := filepath.Join(t.TempDir(), "ai-secret")
	if err := os.WriteFile(path, []byte(base64.StdEncoding.EncodeToString(make([]byte, 32))), 0o600); err != nil {
		t.Fatal(err)
	}
	vault, err := ai.OpenVault(path)
	if err != nil {
		t.Fatal(err)
	}
	store, slow, logger := testStore(t), &slowAI{asked: make(chan struct{}), answer: make(chan struct{})}, slog.New(slog.NewTextHandler(io.Discard, nil))
	server := documented(t, httptest.NewServer(httpapi.NewWithOptions(store, logger, httpapi.Options{PublicURL: publicURL, Rambler: rambler.New(store, slow, vault, logger)})))
	t.Cleanup(server.Close)
	f := &fixture{t, store, server}
	_, owner := f.account("owner")
	done := make(chan int, 5)
	for range 5 { // one more than the places
		go func() {
			b, _ := json.Marshal(map[string]string{"service": "google", "key": testAIKey, "password": testPassword})
			req := f.rawRequest("PUT", "/v1/ai-key", owner.AccessToken, bytes.NewReader(b))
			req.Header.Set("Content-Type", "application/json")
			res, err := server.Client().Do(req)
			if err != nil {
				done <- 0
				return
			}
			res.Body.Close()
			done <- res.StatusCode
		}()
		select {
		case <-slow.asked:
		case status := <-done:
			t.Fatalf("a check that never reached the service: %d", status)
		}
	}
	f.call("POST", "/v1/auth/login", map[string]string{"username": "owner", "password": testPassword}, "", 200)
	close(slow.answer)
	for range 5 {
		if status := <-done; status != 200 {
			t.Errorf("a check that was slow: %d", status)
		}
	}
}
