package httpapi

import (
	"context"
	"net/http"
	"strings"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/auth"
	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// Rambler reads the tasks in a text with an account's own AI key; *rambler.Rambler implements it.
type Rambler interface {
	// Propose returns the tasks in q for the API key whose secret has that digest, and keeps none. The AI is told
	// nothing that key could not read. ErrForbidden, ErrNotFound and ErrNoAIKey as cloud.KeyAccess.RamblerSpaces and
	// the store say; otherwise the errors of the AI service.
	Propose(ctx context.Context, key []byte, q cloud.RamblerText) ([]cloud.ProposedTask, error)
	// SetKey makes key the account's AI key once the service has accepted it. auth.ErrInvalidCredentials when the
	// password is no longer the one of passwordHash.
	SetKey(ctx context.Context, token []byte, userID, passwordHash string, service cloud.AIService, key string) (cloud.AIKey, error)
}

// ramblerRoutes: the account's AI key, with a session, and what an API key does with it (docs/API.md, "Rambler").
// POST /mcp has no tool for it: its client is a model already, which reads a text by itself and creates the tasks.
func (a *API) ramblerRoutes(mux *http.ServeMux) {
	mux.HandleFunc("GET /v1/ai-key", a.limited(a.apiLimiter, false, a.showAIKey))
	mux.Handle("PUT /v1/ai-key", a.attempts(a.authenticated(a.setAIKey)))
	mux.HandleFunc("DELETE /v1/ai-key", a.limited(a.apiLimiter, false, a.deleteAIKey))
	mux.HandleFunc("POST /v1/agent/rambler", a.limited(a.apiLimiter, false, a.agentRambler))
}

// showAIKey: GET /v1/ai-key. 200 with aiKeyDTO, never the key itself; 404 without one.
func (a *API) showAIKey(w http.ResponseWriter, r *http.Request) {
	token := bearerToken(r)
	if token == "" {
		unauthorized(w)
		return
	}
	k, err := a.store.AIKey(r.Context(), auth.TokenHash(token))
	a.answer(w, 200, aiKeyFrom(k), err, "AI key")
}

// setAIKey: PUT /v1/ai-key. The body is aiKeyRequest. In this order: 503 on a server without Rambler; 401 for a wrong
// password; 400 with the field; then what the service says of the key.
func (a *API) setAIKey(w http.ResponseWriter, r *http.Request, account auth.Account) {
	var in aiKeyRequest
	if !decodeJSON(w, r, &in) {
		return
	}
	if a.options.Rambler == nil {
		cloudError(w, cloud.ErrDisabled)
		return
	}
	// The place for hashing is given back before the service is asked: a slow one must not keep others from signing in.
	release, ok := a.hashSlot(w)
	if !ok {
		return
	}
	same := passwordOK(w, account, in.Password)
	release()
	if !same {
		return
	}
	service, key := cloud.AIService(in.Service), strings.TrimSpace(in.Key)
	if !service.Known() {
		cloudError(w, cloud.InvalidField{Field: "service"})
		return
	}
	if !aiKeyValid(key) {
		cloudError(w, cloud.InvalidField{Field: "key"})
		return
	}
	k, err := a.options.Rambler.SetKey(r.Context(), auth.TokenHash(bearerToken(r)), account.ID, account.PasswordHash, service, key)
	if err != nil {
		a.refuseKey(w, err, "AI key save")
		return
	}
	writeJSON(w, 200, aiKeyFrom(k))
}

// aiKeyValid: something that can be a service's key, and go in a header: 16 to 200 visible ASCII characters.
func aiKeyValid(key string) bool {
	return len(key) >= 16 && len(key) <= 200 && !strings.ContainsFunc(key, func(c rune) bool { return c <= ' ' || c > '~' })
}

// deleteAIKey: DELETE /v1/ai-key. 204; 404 without one. It works on a server that no longer has Rambler, too.
func (a *API) deleteAIKey(w http.ResponseWriter, r *http.Request) {
	token := bearerToken(r)
	if token == "" {
		unauthorized(w)
		return
	}
	err := a.store.DeleteAIKey(r.Context(), auth.TokenHash(token))
	a.answer(w, 204, nil, err, "AI key delete")
}

// agentRambler: POST /v1/agent/rambler, with an API key. The body is ramblerRequest; 200 with ramblerDTO. Nothing is
// saved: whoever asked creates the tasks it keeps, and its permissions are checked again then.
func (a *API) agentRambler(w http.ResponseWriter, r *http.Request) {
	key, _, ok := a.agentIn(w, r)
	if !ok {
		return
	}
	var in ramblerRequest
	if !decodeJSONUpTo(w, r, &in, 64) {
		return
	}
	now := time.Now()
	q, err := in.text(now)
	if err != nil {
		cloudError(w, err)
		return
	}
	if a.options.Rambler == nil {
		cloudError(w, cloud.ErrDisabled)
		return
	}
	if !a.ramblerLimiter.allow(string(key), now) {
		rateLimited(w)
		return
	}
	tasks, err := a.options.Rambler.Propose(r.Context(), key, q)
	a.answer(w, 200, ramblerFrom(tasks), err, "rambler")
}
