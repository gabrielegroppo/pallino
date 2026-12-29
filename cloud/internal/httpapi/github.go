package httpapi

import (
	"net/http"
	"strings"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/auth"
	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// gitHubRoutes: the GitHub account whose assigned issues become tasks (docs/API.md, "Issue di GitHub"), managed with
// a session. The issues themselves travel as tasks, in POST /v1/sync. Without a GitHub App every route is 503 disabled.
func (a *API) gitHubRoutes(mux *http.ServeMux) {
	mux.HandleFunc("GET /v1/github", a.limited(a.apiLimiter, false, a.withGitHub(a.gitHub)))
	// Each code is a request of this server to GitHub, which counts them for its whole GitHub App.
	mux.HandleFunc("POST /v1/github", a.limited(a.publicLimiter, true, a.withGitHub(a.connectGitHub)))
	mux.HandleFunc("PATCH /v1/github", a.limited(a.apiLimiter, false, a.withGitHub(a.moveGitHub)))
	mux.HandleFunc("DELETE /v1/github", a.limited(a.apiLimiter, false, a.withGitHub(a.disconnectGitHub)))
	mux.HandleFunc("POST /v1/github/sync", a.limited(a.apiLimiter, false, a.withGitHub(a.syncGitHub)))
}

// withGitHub gives next the digest of the session's token: 503 disabled without a GitHub App, 401 without a token.
func (a *API) withGitHub(next func(w http.ResponseWriter, r *http.Request, token []byte)) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if a.options.GitHub == nil {
			cloudError(w, cloud.ErrDisabled)
			return
		}
		token := bearerToken(r)
		if token == "" {
			unauthorized(w)
			return
		}
		next(w, r, auth.TokenHash(token))
	}
}

// gitHub: GET /v1/github. 200 with gitHubDTO, whose connection is null when there is none.
func (a *API) gitHub(w http.ResponseWriter, r *http.Request, token []byte) {
	c, err := a.store.GitHub(r.Context(), token)
	if err != nil {
		a.refuse(w, err, "github get")
		return
	}
	writeJSON(w, 200, gitHubFrom(c, a.options.GitHub.InstallURL()))
}

// connectGitHub: POST /v1/github. 201 with a pending connection and the code to type on GitHub. While a code is still
// good, asking again only changes the place: GitHub is not asked for another. Nothing is locked while GitHub answers,
// so the store checks the connection again when the code comes.
func (a *API) connectGitHub(w http.ResponseWriter, r *http.Request, token []byte) {
	space, project, ok := gitHubPlace(w, r)
	if !ok {
		return
	}
	who, err := a.store.Principal(r.Context(), token)
	if err != nil {
		a.refuse(w, err, "github connect")
		return
	}
	c, err := a.store.GitHub(r.Context(), token)
	if err == nil && c != nil && c.State == cloud.GitHubActive {
		err = cloud.ErrAlreadyConnected
	}
	if err != nil {
		a.refuse(w, err, "github connect")
		return
	}
	if c != nil && c.State == cloud.GitHubPending && time.Until(c.CodeExpiresAt) > time.Minute {
		c, err = a.store.MoveGitHub(r.Context(), token, space, project)
		a.gitHubChanged(w, 201, c, err, "github connect")
		return
	}
	code, err := a.options.GitHub.Code(r.Context(), who.UserID)
	if err != nil {
		a.refuse(w, err, "github connect")
		return
	}
	c, err = a.store.StartGitHub(r.Context(), token, space, project, code)
	a.gitHubChanged(w, 201, c, err, "github connect")
}

// moveGitHub: PATCH /v1/github. 200 with the connection: new issues go to another place.
func (a *API) moveGitHub(w http.ResponseWriter, r *http.Request, token []byte) {
	space, project, ok := gitHubPlace(w, r)
	if !ok {
		return
	}
	c, err := a.store.MoveGitHub(r.Context(), token, space, project)
	a.gitHubChanged(w, 200, c, err, "github move")
}

// syncGitHub: POST /v1/github/sync. 202: the round starts now, and its tasks come with the synchronization.
func (a *API) syncGitHub(w http.ResponseWriter, r *http.Request, token []byte) {
	if err := a.store.SyncGitHub(r.Context(), token); err != nil {
		a.refuse(w, err, "github sync")
		return
	}
	a.options.GitHub.Wake()
	w.WriteHeader(202)
}

// disconnectGitHub: DELETE /v1/github. 204, also without a connection.
func (a *API) disconnectGitHub(w http.ResponseWriter, r *http.Request, token []byte) {
	if err := a.store.DisconnectGitHub(r.Context(), token); err != nil {
		a.refuse(w, err, "github disconnect")
		return
	}
	w.WriteHeader(204)
}

// gitHubChanged answers a write of the connection, which has something to do now.
func (a *API) gitHubChanged(w http.ResponseWriter, status int, c *cloud.GitHubConnection, err error, operation string) {
	if err != nil {
		a.refuse(w, err, operation)
		return
	}
	a.options.GitHub.Wake()
	writeJSON(w, status, gitHubFrom(c, a.options.GitHub.InstallURL()))
}

func gitHubPlace(w http.ResponseWriter, r *http.Request) (space, project string, ok bool) {
	var in gitHubPlaceRequest
	if !decodeJSON(w, r, &in) {
		return "", "", false
	}
	if !uuidPattern.MatchString(in.SpaceID) {
		cloudError(w, cloud.InvalidField{Field: "space_id"})
		return "", "", false
	}
	if in.ProjectID != nil {
		if !uuidPattern.MatchString(*in.ProjectID) {
			cloudError(w, cloud.InvalidField{Field: "project_id"})
			return "", "", false
		}
		project = strings.ToLower(*in.ProjectID)
	}
	return strings.ToLower(in.SpaceID), project, true
}
