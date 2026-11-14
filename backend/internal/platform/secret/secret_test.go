package secret

import (
	"bytes"
	"testing"
)

func TestRoundTrip(t *testing.T) {
	b, err := New("ZGV2LW9ubHktaW5zZWN1cmUtZGF0YS1rZXktMzJieSE=")
	if err != nil {
		t.Fatal(err)
	}
	s1, _ := b.Seal("12345678901")
	s2, _ := b.Seal("12345678901")
	if bytes.Equal(s1, s2) {
		t.Fatal("same plaintext sealed twice should differ")
	}
	if got, err := b.Open(s1); err != nil || got != "12345678901" {
		t.Fatalf("open = %q, %v", got, err)
	}
	if !bytes.Equal(b.Hash("x"), b.Hash("x")) || bytes.Equal(b.Hash("x"), b.Hash("y")) {
		t.Fatal("hash should be deterministic and distinct")
	}
}
