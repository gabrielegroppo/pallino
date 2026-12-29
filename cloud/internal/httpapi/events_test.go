package httpapi_test

import (
	"context"
	"io"
	"log/slog"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/httpapi"
	"github.com/GabrieleGroppo/pallino/cloud/internal/postgres"
)

// alone is a server that is the only one on its database (Options.SingleInstance), with a heartbeat of its own.
func alone(t *testing.T, heartbeat time.Duration) *fixture {
	t.Helper()
	return newFixtureWith(t, func(o *httpapi.Options) { o.SingleInstance, o.Heartbeat = true, heartbeat })
}

// A quiet stream of a server that is alone on its database asks the database nothing, so that one that suspends when
// idle (Neon) can.
//
// The stream is open and has read its first event, then the server's connections to the database are closed.
//   - The server alone on its database keeps writing heartbeats: it had nothing to ask.
//   - One that may not be alone asks at every heartbeat, and its stream ends.
func TestAQuietStreamLeavesTheDatabaseAlone(t *testing.T) {
	f := newFixture(t)
	_, owner := f.account("owner")
	for _, single := range []bool{true, false} {
		store, err := postgres.Open(context.Background(), testDSN(t, f.store))
		if err != nil {
			t.Fatal(err)
		}
		server := httptest.NewServer(httpapi.NewWithOptions(store, slog.New(slog.NewTextHandler(io.Discard, nil)),
			httpapi.Options{SingleInstance: single, Heartbeat: 20 * time.Millisecond}))
		t.Cleanup(server.Close)
		stream := f.listen(server, owner.AccessToken)
		stream.beat(t)
		store.DB.Close()
		if single {
			for range 5 {
				stream.beat(t)
			}
		} else {
			stream.ended(t)
		}
	}
}

// A server that may share its database finds at its next check a change nobody told it about, as when the
// notification of another process is lost. This is what a server alone does without: every change is its own.
func TestAMissedChangeIsFoundAtTheNextCheck(t *testing.T) {
	f := newFixtureWith(t, func(o *httpapi.Options) { o.Heartbeat = 20 * time.Millisecond })
	user, owner := f.account("owner")
	stream := f.listen(f.server, owner.AccessToken)
	var head int64
	if err := f.store.DB.QueryRow(`UPDATE users SET revision=revision+1 WHERE id=$1 RETURNING revision`, user.ID).Scan(&head); err != nil {
		t.Fatal(err)
	}
	if got := stream.next(t); got != head {
		t.Fatalf("told %d, the head is %d", got, head)
	}
}

// Every change reaches the streams of a server alone on its database, none lost between a heartbeat and the next.
//
// The heartbeats are as close as they can be, so that many changes come while one is being written.
//   - Each of 40 changes made by another device arrives, with the account's head.
func TestAServerAloneTellsEveryChange(t *testing.T) {
	f := alone(t, 50*time.Microsecond)
	_, owner := f.account("owner")
	space := f.space(owner.AccessToken, "Team")
	stream := f.listen(f.server, owner.AccessToken)
	for range 40 {
		f.round(owner.AccessToken, roundWire{Projects: []projectWire{{ID: newUUID(), Space: space.ID, Name: newUUID(), At: past(time.Minute)}}})
		if got, head := stream.next(t), f.round(owner.AccessToken, roundWire{}).Revision; got != head {
			t.Fatalf("told %d, the head is %d", got, head)
		}
	}
}

// A session that ends closes its stream at once, on a server that would not find out at a heartbeat.
//
// The heartbeat is an hour away. The stream is open, then its session ends: by logout, by a new password, by a refresh
// token used twice (whoever else holds the session loses it too), with the account.
func TestAnEndedSessionClosesItsStream(t *testing.T) {
	f := alone(t, time.Hour)
	const password = "a long test passphrase"
	for name, end := range map[string]func(first, current tokensJSON){
		"logout": func(_, current tokensJSON) {
			f.call("POST", "/v1/auth/logout", nil, current.AccessToken, 204)
		},
		"password": func(_, current tokensJSON) {
			f.call("POST", "/v1/users/me/password", map[string]string{"current_password": password, "new_password": "another long test passphrase"}, current.AccessToken, 204)
		},
		"refresh": func(first, _ tokensJSON) {
			f.call("POST", "/v1/auth/refresh", map[string]string{"refresh_token": first.RefreshToken}, "", 401)
		},
		"account": func(_, current tokensJSON) {
			f.call("POST", "/v1/users/me/delete", map[string]string{"password": password}, current.AccessToken, 204)
		},
	} {
		t.Run(name, func(t *testing.T) {
			_, first := f.account(name)
			current := parse[tokensJSON](t, f.call("POST", "/v1/auth/refresh", map[string]string{"refresh_token": first.RefreshToken}, "", 200))
			stream := f.listen(f.server, current.AccessToken)
			end(first, current)
			stream.ended(t)
		})
	}
}
