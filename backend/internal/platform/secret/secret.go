// Package secret encrypts the few fields we must be able to read back (NIN,
// bank account numbers) with AES-256-GCM, and makes keyed hashes for lookups
// that shouldn't need decryption (is this NIN already registered?).
package secret

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"fmt"
)

type Box struct {
	aead    cipher.AEAD
	hashKey []byte
}

// New takes the base64 DATA_KEY (32 bytes).
func New(b64 string) (*Box, error) {
	key, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(key) != 32 {
		return nil, fmt.Errorf("DATA_KEY must be 32 bytes, base64-encoded")
	}
	block, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	aead, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	// Separate key for hashing, derived so one env var is enough.
	m := hmac.New(sha256.New, key)
	m.Write([]byte("transporter/hash"))
	return &Box{aead: aead, hashKey: m.Sum(nil)}, nil
}

// Seal returns nonce || ciphertext.
func (b *Box) Seal(plain string) ([]byte, error) {
	nonce := make([]byte, b.aead.NonceSize())
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	return b.aead.Seal(nonce, nonce, []byte(plain), nil), nil
}

func (b *Box) Open(sealed []byte) (string, error) {
	n := b.aead.NonceSize()
	if len(sealed) < n {
		return "", errors.New("sealed value too short")
	}
	out, err := b.aead.Open(nil, sealed[:n], sealed[n:], nil)
	return string(out), err
}

// Hash is deterministic, so it can back a UNIQUE index.
func (b *Box) Hash(plain string) []byte {
	m := hmac.New(sha256.New, b.hashKey)
	m.Write([]byte(plain))
	return m.Sum(nil)
}
