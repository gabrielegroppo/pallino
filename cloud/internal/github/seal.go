package github

import (
	"crypto/aes"
	"crypto/cipher"
	"encoding/json"
	"errors"
)

// KeySize is the length of the key the secrets are sealed with (GITHUB_TOKEN_KEY), in bytes.
const KeySize = 32

// sealer keeps the secrets of the connections unreadable in the database: AES-256-GCM, with a nonce of its own for
// each, bound to the account it belongs to so that a row can't be given another's.
type sealer struct{ gcm cipher.AEAD }

func newSealer(key []byte) (sealer, error) {
	if len(key) != KeySize {
		return sealer{}, errors.New("the key of the GitHub tokens must be 32 bytes")
	}
	block, err := aes.NewCipher(key)
	if err != nil {
		return sealer{}, err
	}
	gcm, err := cipher.NewGCMWithRandomNonce(block)
	return sealer{gcm}, err
}

func (s sealer) seal(user string, secret any) ([]byte, error) {
	plain, err := json.Marshal(secret)
	if err != nil {
		return nil, err
	}
	return s.gcm.Seal(nil, nil, plain, []byte(user)), nil
}

// open reads what seal wrote: an error for another key, another user, or anything else.
func (s sealer) open(user string, sealed []byte, secret any) error {
	plain, err := s.gcm.Open(nil, nil, sealed, []byte(user))
	if err != nil {
		return err
	}
	return json.Unmarshal(plain, secret)
}
