package httpapi

import (
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// The contract of the GitHub connection (docs/API.md, "Issue di GitHub").

// gitHubPlaceRequest is where new issues go.
type gitHubPlaceRequest struct {
	SpaceID   string  `json:"space_id"`
	ProjectID *string `json:"project_id"`
}

type gitHubDTO struct {
	Connection *gitHubConnectionDTO `json:"connection"`
}

type gitHubConnectionDTO struct {
	State           string     `json:"state"`
	Problem         *string    `json:"problem"`
	UserCode        *string    `json:"user_code"`
	VerificationURL *string    `json:"verification_url"`
	CodeExpiresAt   *time.Time `json:"code_expires_at"`
	Login           *string    `json:"login"`
	SpaceID         *string    `json:"space_id"`
	ProjectID       *string    `json:"project_id"`
	Installed       bool       `json:"installed"`
	InstallURL      string     `json:"install_url"`
	Issues          int        `json:"issues"`
	SyncedAt        *time.Time `json:"synced_at"`
}

func gitHubFrom(c *cloud.GitHubConnection, installURL string) gitHubDTO {
	if c == nil {
		return gitHubDTO{}
	}
	text := func(s string) *string {
		if s == "" {
			return nil
		}
		return &s
	}
	at := func(t time.Time) *time.Time {
		if t.IsZero() {
			return nil
		}
		return &t
	}
	out := &gitHubConnectionDTO{
		State: c.State, Problem: text(c.Problem), Login: text(c.Login), SpaceID: text(c.SpaceID), ProjectID: text(c.ProjectID),
		Installed: c.Installed, InstallURL: installURL, Issues: c.Issues, SyncedAt: at(c.SyncedAt),
	}
	if c.State == cloud.GitHubPending {
		out.UserCode, out.VerificationURL, out.CodeExpiresAt = text(c.UserCode), text(c.VerificationURL), at(c.CodeExpiresAt)
	}
	return gitHubDTO{Connection: out}
}
