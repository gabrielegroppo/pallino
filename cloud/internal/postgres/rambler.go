package postgres

import (
	"context"
	"database/sql"
	"errors"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// Rambler (httpapi.AIKeyStore, rambler.Store): the account's key for an AI service, and what a request of an API key
// may tell the AI. Migration 019.

// AIKey is a read of the session token: the account's AI key, without the key. ErrNotFound when it has none.
func (s *Store) AIKey(ctx context.Context, token []byte) (cloud.AIKey, error) {
	var out cloud.AIKey
	err := s.read(ctx, token, func(tx *sql.Tx, p cloud.Principal) error {
		k, err := aiKeyOf(ctx, tx, p.UserID)
		out = k.AIKey
		return err
	})
	return out, err
}

// aiKeyOf is the AI key of an account, or ErrNotFound.
func aiKeyOf(ctx context.Context, tx *sql.Tx, user string) (cloud.SealedAIKey, error) {
	var k cloud.SealedAIKey
	err := tx.QueryRowContext(ctx, `SELECT service,sealed,ending,updated_at FROM ai_keys WHERE user_id=$1`, user).Scan(&k.Service, &k.Sealed, &k.Ending, &k.UpdatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return k, cloud.ErrNotFound
	}
	k.UpdatedAt = k.UpdatedAt.UTC()
	return k, err
}

// SaveAIKey is a write of the session token: k is the account's AI key from now on, in place of the one it had. The
// password is checked again, as in CreateAPIKey: whoever changes the key receives the account's texts.
func (s *Store) SaveAIKey(ctx context.Context, token []byte, passwordHash string, k cloud.SealedAIKey) (cloud.AIKey, error) {
	var out cloud.AIKey
	err := s.write(ctx, token, func(tx *sql.Tx, p cloud.Principal, _ *writing) error {
		if err := samePassword(ctx, tx, p.UserID, passwordHash); err != nil {
			return err
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO ai_keys(user_id,service,sealed,ending) VALUES($1,$2,$3,$4)
ON CONFLICT (user_id) DO UPDATE SET service=excluded.service,sealed=excluded.sealed,ending=excluded.ending,updated_at=now()`,
			p.UserID, string(k.Service), k.Sealed, k.Ending); err != nil {
			return err
		}
		saved, err := aiKeyOf(ctx, tx, p.UserID)
		out = saved.AIKey
		return err
	})
	return out, err
}

// DeleteAIKey is a write of the session token. ErrNotFound when the account has no AI key.
func (s *Store) DeleteAIKey(ctx context.Context, token []byte) error {
	return s.write(ctx, token, func(tx *sql.Tx, p cloud.Principal, _ *writing) error {
		result, err := tx.ExecContext(ctx, `DELETE FROM ai_keys WHERE user_id=$1`, p.UserID)
		if err != nil {
			return err
		}
		if n, err := result.RowsAffected(); err != nil || n == 0 {
			if err == nil {
				err = cloud.ErrNotFound
			}
			return err
		}
		return nil
	})
}

// KeyRamblerContext is a read: all that Rambler may tell the AI for a request of this key, from one snapshot, and
// the sealed AI key of its account. Spaces are those of cloud.KeyAccess.RamblerSpaces, only space when it is not
// empty, each with its projects when the key may read them. Whatever it leaves out never reaches the AI.
//
// It refuses as RamblerSpaces does, then with ErrNoAIKey.
func (s *Store) KeyRamblerContext(ctx context.Context, key []byte, space string) (cloud.RamblerContext, error) {
	var out cloud.RamblerContext
	err := s.keyRead(ctx, key, func(tx *sql.Tx, k cloud.KeyAccess) error {
		allowed, err := k.RamblerSpaces(space)
		if err != nil {
			return err
		}
		out.UserID = k.UserID
		out.Key, err = aiKeyOf(ctx, tx, k.UserID)
		if errors.Is(err, cloud.ErrNotFound) {
			return cloud.ErrNoAIKey
		}
		if err != nil {
			return err
		}
		spaces, err := spaceList(ctx, tx, k.UserID, space)
		if err != nil {
			return err
		}
		for _, sp := range spaces {
			if !allowed[sp.ID] {
				continue
			}
			in := cloud.RamblerSpace{ID: sp.ID, Name: sp.Name, MembershipID: sp.MembershipID, Members: sp.Members}
			if k.Sees(sp.ID, cloud.KindProject) {
				if in.Projects, err = projectsIn(ctx, tx, sp.ID); err != nil {
					return err
				}
			}
			out.Spaces = append(out.Spaces, in)
		}
		return nil
	})
	return out, err
}
