package main

import (
	"crypto/rand"
	"crypto/rsa"
	"encoding/base64"
	"strings"
	"testing"
)

func TestEncodeAdbPublicKeySize(t *testing.T) {
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatalf("generate key: %v", err)
	}
	encoded, err := encodeAdbPublicKey(&key.PublicKey)
	if err != nil {
		t.Fatalf("encode pubkey: %v", err)
	}
	parts := strings.SplitN(strings.TrimRight(string(encoded), "\x00"), " ", 2)
	if len(parts) != 2 || parts[1] != "nexo@android" {
		t.Fatalf("unexpected pubkey suffix: %q", string(encoded))
	}
	raw, err := base64.StdEncoding.DecodeString(parts[0])
	if err != nil {
		t.Fatalf("base64 decode: %v", err)
	}
	if len(raw) != 524 {
		t.Fatalf("expected 524-byte Android RSAPublicKey struct, got %d", len(raw))
	}
}

func TestVersionAndHelpReturnZero(t *testing.T) {
	if rc := run([]string{"version"}); rc != 0 {
		t.Fatalf("expected version rc=0, got %d", rc)
	}
	if rc := run([]string{"help"}); rc != 0 {
		t.Fatalf("expected help rc=0, got %d", rc)
	}
}
