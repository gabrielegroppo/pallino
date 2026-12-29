package ai

import (
	"crypto/aes"
	"crypto/cipher"
	"encoding/base64"
	"errors"
	"os"
	"strings"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// Vault seals the accounts' AI keys with the server's own secret, so that a copy of the database alone opens none.
type Vault struct{ aead cipher.AEAD }

// OpenVault reads the server's secret (AI_SECRET_FILE): 32 random bytes in base64, as `openssl rand -base64 32`
// writes them.
func OpenVault(path string) (*Vault, error) {
	b, err := os.ReadFile(path)
	if err != nil {
		return nil, errors.New("cannot read AI_SECRET_FILE")
	}
	secret, err := base64.StdEncoding.DecodeString(strings.TrimSpace(string(b)))
	if err != nil || len(secret) != 32 {
		return nil, errors.New("AI_SECRET_FILE must hold 32 bytes in base64")
	}
	block, err := aes.NewCipher(secret)
	if err != nil {
		return nil, err
	}
	aead, err := cipher.NewGCMWithRandomNonce(block)
	if err != nil {
		return nil, err
	}
	return &Vault{aead}, nil
}

// Seal encrypts the key of an account for a service. What it returns opens only for the same account and service: a
// row moved to another account is of no use there.
func (v *Vault) Seal(userID string, service cloud.AIService, key string) []byte {
	return v.aead.Seal(nil, nil, []byte(key), owner(userID, service))
}

// Open decrypts what Seal returned. It fails when the server's secret is not the one it was sealed with.
func (v *Vault) Open(userID string, service cloud.AIService, sealed []byte) (string, error) {
	key, err := v.aead.Open(nil, nil, sealed, owner(userID, service))
	if err != nil {
		return "", errors.New("sealed with another secret, or for another account")
	}
	return string(key), nil
}

func owner(userID string, service cloud.AIService) []byte {
	return []byte("pallino ai key\x00" + userID + "\x00" + string(service))
}
