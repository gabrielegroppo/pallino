package ai

import (
	"bytes"
	"encoding/base64"
	"os"
	"path/filepath"
	"testing"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

func vault(t *testing.T, secret string) (*Vault, error) {
	t.Helper()
	path := filepath.Join(t.TempDir(), "ai-secret")
	if err := os.WriteFile(path, []byte(secret), 0o600); err != nil {
		t.Fatal(err)
	}
	return OpenVault(path)
}

func secretOf(b byte) string { return base64.StdEncoding.EncodeToString(bytes.Repeat([]byte{b}, 32)) }

// A sealed key opens for its account and its service, with the secret it was sealed with, and for nothing else.
func TestVault(t *testing.T) {
	v, err := vault(t, secretOf(1)+"\n")
	if err != nil {
		t.Fatal(err)
	}
	sealed := v.Seal("anna", cloud.AIGoogle, "the key of anna")
	if bytes.Contains(sealed, []byte("anna")) {
		t.Error("the key is in clear")
	}
	if key, err := v.Open("anna", cloud.AIGoogle, sealed); err != nil || key != "the key of anna" {
		t.Errorf("opened %q, %v", key, err)
	}
	if bytes.Equal(sealed, v.Seal("anna", cloud.AIGoogle, "the key of anna")) {
		t.Error("the same key sealed twice is the same: the nonce is not random")
	}
	other, err := vault(t, secretOf(2))
	if err != nil {
		t.Fatal(err)
	}
	changed := bytes.Clone(sealed)
	changed[len(changed)-1] ^= 1
	for name, open := range map[string]func() (string, error){
		"another account": func() (string, error) { return v.Open("bruno", cloud.AIGoogle, sealed) },
		"another service": func() (string, error) { return v.Open("anna", cloud.AIMistral, sealed) },
		"another secret":  func() (string, error) { return other.Open("anna", cloud.AIGoogle, sealed) },
		"changed":         func() (string, error) { return v.Open("anna", cloud.AIGoogle, changed) },
		"too short":       func() (string, error) { return v.Open("anna", cloud.AIGoogle, sealed[:5]) },
	} {
		if key, err := open(); err == nil {
			t.Errorf("%s: opened %q", name, key)
		}
	}
}

// A secret that is missing, short or not in base64 stops the server at start.
func TestVaultSecret(t *testing.T) {
	for _, bad := range []string{"", "not base64!", base64.StdEncoding.EncodeToString(make([]byte, 16))} {
		if _, err := vault(t, bad); err == nil {
			t.Errorf("%q accepted", bad)
		}
	}
	if _, err := OpenVault(filepath.Join(t.TempDir(), "missing")); err == nil {
		t.Error("a missing file accepted")
	}
}
