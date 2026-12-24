package auth

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"regexp"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type sentMail struct{ To, Subject, Body string }

// outbox remembers every email so a test can read the code.
type outbox struct {
	mu   sync.Mutex
	sent []sentMail
}

func (o *outbox) Send(_ context.Context, to, subject, body string) error {
	o.mu.Lock()
	defer o.mu.Unlock()
	o.sent = append(o.sent, sentMail{to, subject, body})
	return nil
}

func (o *outbox) last() sentMail {
	o.mu.Lock()
	defer o.mu.Unlock()
	if len(o.sent) == 0 {
		return sentMail{}
	}
	return o.sent[len(o.sent)-1]
}

func (o *outbox) count() int {
	o.mu.Lock()
	defer o.mu.Unlock()
	return len(o.sent)
}

var sixDigits = regexp.MustCompile(`\b\d{6}\b`)

type emailSite struct {
	t      *testing.T
	pool   *pgxpool.Pool
	mux    *http.ServeMux
	tokens *Tokens
	mail   *outbox
}

func newEmailSite(t *testing.T) *emailSite {
	t.Helper()
	pool := dbtest.New(t)
	tokens := NewTokens("test-secret", 15*time.Minute)
	m := &outbox{}
	svc := NewService(Config{Secret: "test-secret", OTPTTL: 10 * time.Minute, MaxAttempts: 3, RefreshTTL: time.Hour}, pool, tokens, m)
	mux := http.NewServeMux()
	NewHandler(svc, nil).Routes(mux, httpx.Guards{User: tokens.Require()})
	return &emailSite{t, pool, mux, tokens, m}
}

// post calls the API as userID, or with no token when userID is empty.
func (s *emailSite) post(userID, path, body string) *httptest.ResponseRecorder {
	s.t.Helper()
	r := httptest.NewRequest(http.MethodPost, path, strings.NewReader(body))
	if userID != "" {
		token, err := s.tokens.IssueAccess(userID, "rider")
		if err != nil {
			s.t.Fatal(err)
		}
		r.Header.Set("Authorization", "Bearer "+token)
	}
	w := httptest.NewRecorder()
	s.mux.ServeHTTP(w, r)
	return w
}

func (s *emailSite) want(w *httptest.ResponseRecorder, status int, what string) {
	s.t.Helper()
	if w.Code != status {
		s.t.Fatalf("%s: HTTP %d %s, want %d", what, w.Code, w.Body, status)
	}
}

func (s *emailSite) emailOf(userID string) string {
	return dbtest.One[string](s.t, s.pool, `SELECT email::text FROM users WHERE id = $1`, userID)
}

// ask requests a change and returns the code that was emailed.
func (s *emailSite) ask(userID, email string) string {
	s.t.Helper()
	s.want(s.post(userID, "/v1/me/email", `{"email":"`+email+`"}`), http.StatusAccepted, "asking for a code")
	return sixDigits.FindString(s.mail.last().Body)
}

func TestChangingTheEmailNeedsTheCodeSentToTheNewAddress(t *testing.T) {
	s := newEmailSite(t)
	user := dbtest.User(t, s.pool, "Ada Obi")
	old := s.emailOf(user)

	w := s.post(user, "/v1/me/email", `{"email":"  New.Address@Example.com "}`)
	s.want(w, http.StatusAccepted, "asking for a code")
	var asked map[string]string
	if err := json.Unmarshal(w.Body.Bytes(), &asked); err != nil || asked["status"] != "code sent" {
		t.Fatalf("body %s", w.Body)
	}
	mail := s.mail.last()
	if mail.To != "new.address@example.com" {
		t.Fatalf("the code went to %q, want the new address", mail.To)
	}
	code := sixDigits.FindString(mail.Body)
	if code == "" {
		t.Fatalf("no code in %q", mail.Body)
	}
	if got := s.emailOf(user); got != old {
		t.Fatalf("the email changed to %q before the code was typed", got)
	}

	w = s.post(user, "/v1/me/email/confirm", `{"email":"new.address@example.com","code":"`+code+`"}`)
	s.want(w, http.StatusOK, "confirming")
	var done map[string]string
	if err := json.Unmarshal(w.Body.Bytes(), &done); err != nil || done["email"] != "new.address@example.com" {
		t.Fatalf("body %s", w.Body)
	}
	if got := s.emailOf(user); got != "new.address@example.com" {
		t.Fatalf("email is %q", got)
	}
	if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM email_changes WHERE user_id = $1`, user); n != 0 {
		t.Fatalf("%d pending changes left", n)
	}
	if notice := s.mail.last(); notice.To != old || !strings.Contains(notice.Body, "new.address@example.com") {
		t.Fatalf("the old address was not told: %+v", notice)
	}
	// The code works once.
	s.want(s.post(user, "/v1/me/email/confirm", `{"email":"new.address@example.com","code":"`+code+`"}`), http.StatusBadRequest, "using the code twice")
}

func TestAWrongCodeChangesNothingAndTooManyTriesNeedANewCode(t *testing.T) {
	s := newEmailSite(t)
	user := dbtest.User(t, s.pool, "Ada Obi")
	old := s.emailOf(user)
	code := s.ask(user, "new@example.com")
	wrong := "000000"
	if code == wrong {
		wrong = "111111"
	}
	confirm := func(c string) *httptest.ResponseRecorder {
		return s.post(user, "/v1/me/email/confirm", `{"email":"new@example.com","code":"`+c+`"}`)
	}
	w := confirm(wrong)
	s.want(w, http.StatusBadRequest, "a wrong code")
	if !strings.Contains(w.Body.String(), "not right") {
		t.Fatalf("message: %s", w.Body)
	}
	for i := 0; i < 2; i++ { // MaxAttempts is 3
		s.want(confirm(wrong), http.StatusBadRequest, "a wrong code")
	}
	w = confirm(code)
	s.want(w, http.StatusBadRequest, "the right code after too many tries")
	if !strings.Contains(w.Body.String(), "new code") {
		t.Fatalf("message: %s", w.Body)
	}
	if got := s.emailOf(user); got != old {
		t.Fatalf("email changed to %q", got)
	}
	// The code can't be confirmed for an address it was not sent to.
	s.want(s.post(user, "/v1/me/email/confirm", `{"email":"other@example.com","code":"`+code+`"}`), http.StatusBadRequest, "another address")
}

func TestAnExpiredCodeNeedsANewOne(t *testing.T) {
	s := newEmailSite(t)
	user := dbtest.User(t, s.pool, "Ada Obi")
	old := s.emailOf(user)
	code := s.ask(user, "new@example.com")
	if _, err := s.pool.Exec(context.Background(), `UPDATE email_changes SET expires_at = now() - interval '1 minute' WHERE user_id = $1`, user); err != nil {
		t.Fatal(err)
	}
	w := s.post(user, "/v1/me/email/confirm", `{"email":"new@example.com","code":"`+code+`"}`)
	s.want(w, http.StatusBadRequest, "an expired code")
	if !strings.Contains(w.Body.String(), "new code") {
		t.Fatalf("message: %s", w.Body)
	}
	if got := s.emailOf(user); got != old {
		t.Fatalf("email changed to %q", got)
	}
}

func TestAnEmailAnotherAccountUsesIsRefused(t *testing.T) {
	s := newEmailSite(t)
	user := dbtest.User(t, s.pool, "Ada Obi")
	other := dbtest.User(t, s.pool, "Bola Eze")
	w := s.post(user, "/v1/me/email", `{"email":"`+strings.ToUpper(s.emailOf(other))+`"}`)
	s.want(w, http.StatusConflict, "an email in use")
	if !strings.Contains(w.Body.String(), "that email is already used by another account") {
		t.Fatalf("message: %s", w.Body)
	}
	if s.mail.count() != 0 {
		t.Fatal("a code was sent for an email that is taken")
	}

	// Taken between the code and the confirm: refused at the end too.
	code := s.ask(user, "late@example.com")
	if _, err := s.pool.Exec(context.Background(), `UPDATE users SET email = 'late@example.com' WHERE id = $1`, other); err != nil {
		t.Fatal(err)
	}
	s.want(s.post(user, "/v1/me/email/confirm", `{"email":"late@example.com","code":"`+code+`"}`), http.StatusConflict, "taken before confirming")
}

func TestEmailChangeChecksTheAddressAndSlowsRepeats(t *testing.T) {
	s := newEmailSite(t)
	user := dbtest.User(t, s.pool, "Ada Obi")
	s.want(s.post(user, "/v1/me/email", `{"email":"not an email"}`), http.StatusBadRequest, "a bad address")
	s.want(s.post(user, "/v1/me/email", `{"email":"`+strings.ToUpper(s.emailOf(user))+`"}`), http.StatusBadRequest, "the same address")
	s.ask(user, "new@example.com")
	s.want(s.post(user, "/v1/me/email", `{"email":"new@example.com"}`), http.StatusTooManyRequests, "asking again at once")
}

func TestEmailChangeNeedsASignedInUser(t *testing.T) {
	s := newEmailSite(t)
	s.want(s.post("", "/v1/me/email", `{"email":"new@example.com"}`), http.StatusUnauthorized, "asking without a token")
	s.want(s.post("", "/v1/me/email/confirm", `{"email":"new@example.com","code":"123456"}`), http.StatusUnauthorized, "confirming without a token")
	if s.mail.count() != 0 {
		t.Fatal("an email was sent to a caller who is not signed in")
	}
}
