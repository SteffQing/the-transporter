package identity

import (
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestNinjaStartLink(t *testing.T) {
	var got map[string]any
	var path, auth string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		path, auth = r.URL.Path, r.Header.Get("Authorization")
		json.NewDecoder(r.Body).Decode(&got)
		w.WriteHeader(201)
		w.Write([]byte(`{"id":"vl_1","url":"https://kyc.ninja.ng/l/abc","expires_at":"2026-11-15T10:00:00Z","status":"open","sandbox":true}`))
	}))
	defer srv.Close()
	n := &Ninja{BaseURL: srv.URL, SecretKey: "sk_test", FlowID: "vf_123"}
	l, err := n.StartLink(context.Background(), "check:42", "Olatunde Stephen Olagbadun")
	if err != nil || l.URL != "https://kyc.ninja.ng/l/abc" {
		t.Fatal(l, err)
	}
	vals := got["values"].(map[string]any)
	if path != "/api/flows/vf_123/links" || auth != "Bearer sk_test" || got["customer_ref"] != "check:42" ||
		vals["first_name"] != "Olatunde" || vals["last_name"] != "Olagbadun" {
		t.Fatalf("request: %s %s %v", path, auth, got)
	}
}

func TestNinjaWebhook(t *testing.T) {
	n := &Ninja{WebhookSecret: "whsec"}
	body := `{"event":"verification.completed","event_id":"ev_1","data":{"verification_id":"ver_9","customer_ref":"check:42","outcome":"verified","score":97,"face_score":95,"sandbox":true}}`
	sign := func(b string) string {
		m := hmac.New(sha256.New, []byte("whsec"))
		m.Write([]byte(b))
		return "hmac-sha256=" + hex.EncodeToString(m.Sum(nil))
	}
	req := func(sig string) *http.Request {
		r := httptest.NewRequest("POST", "/", strings.NewReader(body))
		r.Header.Set("X-Ninja-Signature", sig)
		return r
	}
	if _, _, err := n.ParseWebhook(req("hmac-sha256=00")); !errors.Is(err, ErrBadSignature) {
		t.Fatal("bad signature accepted")
	}
	res, ok, err := n.ParseWebhook(req(sign(body)))
	if err != nil || !ok || res.Ref != "check:42" || res.Outcome != "verified" || *res.FaceScore != 95 || !res.Sandbox {
		t.Fatal(res, ok, err)
	}
}
