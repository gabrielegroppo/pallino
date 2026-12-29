package httpapi

import (
	"context"
	"fmt"
	"net/http"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/auth"
	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// eventRoutes: the stream that says something changed, GET /v1/events.
func (a *API) eventRoutes(mux *http.ServeMux) {
	mux.HandleFunc("GET /v1/events", a.limited(a.apiLimiter, false, a.events))
}

func (a *API) events(w http.ResponseWriter, r *http.Request) {
	token := bearerToken(r)
	if token == "" {
		unauthorized(w)
		return
	}
	digest := auth.TokenHash(token)
	authCtx, stopAuth := context.WithTimeout(r.Context(), 5*time.Second)
	p, err := a.store.Principal(authCtx, digest)
	stopAuth()
	if err != nil {
		cloudError(w, err)
		return
	}
	select {
	case a.streamSlots <- struct{}{}:
		defer func() { <-a.streamSlots }()
	default:
		rateLimited(w)
		return
	}
	rc := http.NewResponseController(w)
	if err = rc.SetWriteDeadline(time.Now().Add(10 * time.Second)); err != nil {
		cloudError(w, err)
		return
	}
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("X-Accel-Buffering", "no")
	ctx, cancel := context.WithDeadline(r.Context(), p.Expires)
	defer cancel()
	ticker := time.NewTicker(a.options.Heartbeat)
	defer ticker.Stop()
	var changed <-chan struct{}
	var revision, previous int64
	first, ask := true, true
	for {
		if ask {
			// The next signal is awaited from before the question, and only from there: a round that asks nothing keeps
			// waiting for the same one, or a change made meanwhile would be lost.
			changed = a.changes(p.UserID)
			checkCtx, stop := context.WithTimeout(ctx, 5*time.Second)
			snapshot, e := a.store.Execute(checkCtx, digest, cloud.Command{Op: "account.revision"})
			stop()
			if e != nil {
				if first {
					cloudError(w, e)
				}
				return
			}
			var ok bool
			if revision, ok = snapshot.(int64); !ok {
				return
			}
		}
		if err = rc.SetWriteDeadline(time.Now().Add(10 * time.Second)); err != nil {
			return
		}
		if first || revision != previous {
			_, err = fmt.Fprintf(w, "event: changed\ndata: {\"revision\":%d}\n\n", revision)
			previous = revision
			first = false
		} else {
			_, err = fmt.Fprint(w, ": heartbeat\n\n")
		}
		if err != nil {
			return
		}
		if err = rc.Flush(); err != nil {
			return
		}
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			// With other processes on the database, asking again makes up for a notification that was lost. Alone, there
			// is nothing to learn, and a question every heartbeat would keep a database that suspends when idle awake.
			ask = !a.options.SingleInstance
		case <-changed:
			ask = true
		}
	}
}

// changes is closed at the next change that concerns the account.
func (a *API) changes(user string) <-chan struct{} {
	if targeted, ok := a.store.(interface{ ChangesFor(string) <-chan struct{} }); ok {
		return targeted.ChangesFor(user)
	}
	return a.store.Changes()
}
