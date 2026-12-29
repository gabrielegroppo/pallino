package main

import (
	"context"
	"crypto/rand"
	"database/sql"
	"net/url"
	"os"
	"strings"
	"testing"
	"testing/synctest"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/postgres"
)

// The cleanup runs a minute after the start, for a server that never stays up a whole day, and then once a day: a
// database that suspends when idle is not woken every hour for it.
func TestCleanupOnceADay(t *testing.T) {
	synctest.Test(t, func(t *testing.T) {
		start := time.Now()
		var runs []time.Duration
		ctx, cancel := context.WithCancel(t.Context())
		done := make(chan struct{})
		go func() {
			defer close(done)
			clean(ctx, func(context.Context) { runs = append(runs, time.Since(start)) })
		}()
		time.Sleep(3 * 24 * time.Hour)
		cancel()
		<-done
		want := []time.Duration{time.Minute, 24*time.Hour + time.Minute, 48*time.Hour + time.Minute}
		if len(runs) != len(want) {
			t.Fatalf("ran at %v, want %v", runs, want)
		}
		for i := range want {
			if runs[i] != want[i] {
				t.Fatalf("ran at %v, want %v", runs, want)
			}
		}
	})
}

// The server doesn't start on a database that is behind: the healthcheck of the release asks only whether the process
// answers, so nobody would notice after.
//   - On an empty schema, open refuses.
//   - After the migrations, it opens.
func TestTheServerNeedsItsSchema(t *testing.T) {
	dsn := emptySchema(t)
	ctx := context.Background()
	if store, err := open(ctx, dsn); err == nil {
		store.DB.Close()
		t.Fatal("opened a database without the schema")
	}
	db, err := sql.Open("pgx", dsn)
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	if err = postgres.Migrate(ctx, db); err != nil {
		t.Fatal(err)
	}
	store, err := open(ctx, dsn)
	if err != nil {
		t.Fatal(err)
	}
	store.DB.Close()
}

// emptySchema makes a schema for the test, dropped at its end, and returns the DSN of who works in it.
func emptySchema(t *testing.T) string {
	t.Helper()
	dsn := os.Getenv("TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("TEST_DATABASE_URL is not set")
	}
	db, err := sql.Open("pgx", dsn)
	if err != nil {
		t.Fatal(err)
	}
	schema := "api_" + strings.ToLower(rand.Text())
	if _, err = db.Exec(`CREATE SCHEMA ` + schema); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		_, _ = db.Exec(`DROP SCHEMA ` + schema + ` CASCADE`)
		db.Close()
	})
	u, err := url.Parse(dsn)
	if err != nil {
		t.Fatal(err)
	}
	q := u.Query()
	q.Set("search_path", schema)
	u.RawQuery = q.Encode()
	return u.String()
}
