package mail

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestResendSenderSendsEmail(t *testing.T) {
	var got struct {
		method, path, auth, contentType string
		body                            map[string]any
	}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		got.method = r.Method
		got.path = r.URL.Path
		got.auth = r.Header.Get("Authorization")
		got.contentType = r.Header.Get("Content-Type")
		_ = json.NewDecoder(r.Body).Decode(&got.body)
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte(`{"id":"email_1"}`))
	}))
	defer srv.Close()

	var s Sender = ResendSender{APIKey: "re_test", From: "Transporter <no-reply@example.com>", BaseURL: srv.URL}
	err := s.Send(context.Background(), "ada@example.com", "Your sign-in code", "Your sign-in code is 123456.")
	if err != nil {
		t.Fatal(err)
	}
	if got.method != http.MethodPost || got.path != "/emails" {
		t.Errorf("request = %s %s, want POST /emails", got.method, got.path)
	}
	if got.auth != "Bearer re_test" {
		t.Errorf("Authorization = %q, want the API key as a bearer token", got.auth)
	}
	if !strings.HasPrefix(got.contentType, "application/json") {
		t.Errorf("Content-Type = %q", got.contentType)
	}
	if got.body["from"] != "Transporter <no-reply@example.com>" || got.body["subject"] != "Your sign-in code" ||
		got.body["text"] != "Your sign-in code is 123456." {
		t.Errorf("body = %v", got.body)
	}
	to, _ := got.body["to"].([]any)
	if len(to) != 1 || to[0] != "ada@example.com" {
		t.Errorf("to = %v, want [ada@example.com]", got.body["to"])
	}
}

func TestResendSenderReportsAPIError(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnprocessableEntity)
		_, _ = w.Write([]byte(`{"statusCode":422,"message":"You can only send testing emails to your own email address"}`))
	}))
	defer srv.Close()

	s := ResendSender{APIKey: "re_test", From: "onboarding@resend.dev", BaseURL: srv.URL}
	err := s.Send(context.Background(), "ada@example.com", "Your sign-in code", "code 123456")

	if err == nil {
		t.Fatal("want an error for a 422 response")
	}
	if !strings.Contains(err.Error(), "HTTP 422") || !strings.Contains(err.Error(), "testing emails") {
		t.Errorf("err = %v, want the status and Resend's message", err)
	}
}

func TestResendSenderNetworkError(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {}))
	url := srv.URL
	srv.Close()

	s := ResendSender{APIKey: "re_test", From: "no-reply@example.com", BaseURL: url}
	err := s.Send(context.Background(), "ada@example.com", "Your sign-in code", "code 123456")

	if err == nil || !strings.HasPrefix(err.Error(), "resend: ") {
		t.Errorf("err = %v, want a wrapped resend error", err)
	}
}
