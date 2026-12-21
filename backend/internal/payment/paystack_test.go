package payment

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestPaystackNames(t *testing.T) {
	lists := 0
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Authorization") != "Bearer sk_test_x" {
			w.WriteHeader(http.StatusUnauthorized)
			_, _ = io.WriteString(w, `{"status":false,"message":"Invalid key"}`)
			return
		}
		if r.URL.Path == "/bank" {
			lists++
			_, _ = io.WriteString(w, `{"status":true,"data":[{"name":"GTBank","code":"058","active":true},{"name":"Again","code":"058","active":true},{"name":"Closed","code":"9","active":false}]}`)
			return
		}
		switch r.URL.Query().Get("account_number") {
		case "0123456789":
			_, _ = io.WriteString(w, `{"status":true,"data":{"account_name":"ADA OBI"}}`)
		case "0000000000":
			w.WriteHeader(http.StatusUnprocessableEntity)
			_, _ = io.WriteString(w, `{"status":false,"message":"Could not resolve account name. Check parameters or try again."}`)
		default:
			w.WriteHeader(http.StatusTooManyRequests)
			_, _ = io.WriteString(w, `{"status":false,"message":"daily limit exceeded"}`)
		}
	}))
	defer srv.Close()
	ctx := context.Background()
	p := &PaystackNames{Provider: &Mock{}, SecretKey: "sk_test_x", BaseURL: srv.URL}

	for range 2 {
		if banks, err := p.Banks(ctx); err != nil || len(banks) != 1 || banks[0].Name != "GTBank" {
			t.Fatalf("banks = %v, %v", banks, err)
		}
	}
	if lists != 1 {
		t.Errorf("the bank list was fetched %d times, want once", lists)
	}
	if name, err := p.ResolveAccount(ctx, "058", "0123456789"); err != nil || name != "ADA OBI" {
		t.Errorf("name = %q, %v", name, err)
	}
	if _, err := p.ResolveAccount(ctx, "058", "0000000000"); !errors.Is(err, ErrAccountNotFound) {
		t.Errorf("wrong number: %v", err)
	}
	if _, err := p.ResolveAccount(ctx, "058", "1111111111"); err == nil || errors.Is(err, ErrAccountNotFound) {
		t.Errorf("a limit must not look like a wrong number: %v", err)
	}
}
