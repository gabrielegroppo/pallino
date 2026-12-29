// Package rambler turns a text written, or dictated, in one breath into the tasks it holds, with the AI of the account
// that asks. It proposes them and keeps nothing: neither the text nor what the AI said is ever stored or logged.
package rambler

import (
	"context"
	"errors"
	"log/slog"

	"github.com/GabrieleGroppo/pallino/cloud/internal/ai"
	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// Store is what Rambler asks of storage; *postgres.Store implements it.
type Store interface {
	// KeyRamblerContext is all the AI may be told for a request of an API key: what it leaves out, the AI never sees.
	KeyRamblerContext(ctx context.Context, key []byte, space string) (cloud.RamblerContext, error)
	// SaveAIKey makes k the account's AI key; auth.ErrInvalidCredentials when the password is no longer passwordHash.
	SaveAIKey(ctx context.Context, token []byte, passwordHash string, k cloud.SealedAIKey) (cloud.AIKey, error)
}

// AI answers questions with an account's key; *ai.Client implements it.
type AI interface {
	Check(ctx context.Context, service cloud.AIService, key string) error
	Ask(ctx context.Context, service cloud.AIService, key string, q ai.Question) (string, error)
}

type Rambler struct {
	store  Store
	ai     AI
	vault  *ai.Vault
	logger *slog.Logger
}

func New(store Store, client AI, vault *ai.Vault, logger *slog.Logger) *Rambler {
	return &Rambler{store: store, ai: client, vault: vault, logger: logger}
}

// maxTokens leaves room for thirty tasks and the thoughts before them.
const maxTokens = 16384

// Propose reads the tasks in a text for the API key whose secret has that digest, in the order they are said. It
// refuses as KeyRamblerContext does, and with the errors of the AI (cloud.ErrAIKeyRejected and those after it).
func (r *Rambler) Propose(ctx context.Context, key []byte, q cloud.RamblerText) ([]cloud.ProposedTask, error) {
	in, err := r.store.KeyRamblerContext(ctx, key, q.SpaceID)
	if err != nil {
		return nil, err
	}
	secret, err := r.vault.Open(in.UserID, in.Key.Service, in.Key.Sealed)
	if err != nil {
		r.logger.Error("AI key not opened", "error", err)
		return nil, cloud.ErrAIKeyRejected
	}
	raw, err := r.ai.Ask(ctx, in.Key.Service, secret, ai.Question{Instructions: prompt, Input: input(q, in.Spaces), MaxTokens: maxTokens})
	if err != nil {
		if errors.Is(err, cloud.ErrAIFailed) {
			r.logger.Warn("AI request failed", "service", in.Key.Service, "error", err)
		}
		return nil, err
	}
	tasks, err := proposals(raw, q, in.Spaces)
	if err != nil {
		r.logger.Warn("AI answer refused", "service", in.Key.Service, "error", err)
		return nil, cloud.ErrAIFailed
	}
	return tasks, nil
}

// SetKey makes key the AI key of an account, once its service has accepted it.
func (r *Rambler) SetKey(ctx context.Context, token []byte, userID, passwordHash string, service cloud.AIService, key string) (cloud.AIKey, error) {
	if err := r.ai.Check(ctx, service, key); err != nil {
		return cloud.AIKey{}, err
	}
	return r.store.SaveAIKey(ctx, token, passwordHash, cloud.SealedAIKey{
		AIKey: cloud.AIKey{Service: service, Ending: key[len(key)-4:]}, Sealed: r.vault.Seal(userID, service, key),
	})
}
