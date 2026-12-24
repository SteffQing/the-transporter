package alerts

import (
	"context"
	"errors"
	"slices"
	"strings"
	"testing"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/push"
)

type letter struct{ to, body string }

type post struct {
	sent []letter
	down bool
}

func (p *post) Send(_ context.Context, to, _, body string) error {
	if p.down {
		return errors.New("mail is down")
	}
	p.sent = append(p.sent, letter{to, body})
	return nil
}

// take returns who was written to since the last call.
func (p *post) take() (to []string, all string) {
	for _, l := range p.sent {
		to = append(to, strings.Split(l.to, "@")[0])
		all += l.body + "\n"
	}
	p.sent = nil
	slices.Sort(to)
	return to, all
}

func setup(t *testing.T) (*Service, *pgxpool.Pool, *post, func(sql string, args ...any)) {
	t.Helper()
	pool := dbtest.New(t)
	exec := func(sql string, args ...any) {
		t.Helper()
		if _, err := pool.Exec(context.Background(), sql, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO users (email, full_name, admin_role) VALUES ('ada@x.com', 'Ada', 'admin'), ('sam@x.com', 'Sam', 'super_admin'), ('pat@x.com', 'Pat Passenger', NULL)`)
	p := &post{}
	return New(pool, push.New(pool, nil, nil), p, "https://admin.example/"), pool, p, exec
}

const (
	addCheck      = `INSERT INTO checks (user_id, kind) SELECT id, 'nin' FROM users WHERE email = 'pat@x.com'`
	addWithdrawal = `INSERT INTO transfers (kind, user_id, amount_kobo, reference, status, requested_at)
		SELECT 'refund', id, 123400, gen_random_uuid()::text, 'requested', now() FROM users WHERE email = 'pat@x.com'`
	later = `UPDATE alert_emails SET sent_at = sent_at - interval '16 minutes'`
)

func TestEmailsAreRareAndSayNothingPersonal(t *testing.T) {
	s, pool, p, exec := setup(t)
	round := func(want ...string) string {
		t.Helper()
		// A new Service each time: the limits must not live in memory.
		if err := New(pool, s.push, p, s.site).Email(context.Background()); err != nil {
			t.Fatal(err)
		}
		to, all := p.take()
		if !slices.Equal(to, want) {
			t.Fatalf("wrote to %v, want %v", to, want)
		}
		return all
	}
	round() // nothing is waiting

	exec(addCheck)
	if all := round("ada", "sam"); !strings.Contains(all, "1 check is waiting") || strings.Contains(all, "Pat") {
		t.Fatalf("said %q", all)
	}
	exec(addWithdrawal)
	round() // too soon
	exec(later)
	all := round("sam") // money is for super admins only
	if !strings.Contains(all, "1 withdrawal is waiting") || strings.Contains(all, "1234") || strings.Contains(all, "1,234") {
		t.Fatalf("said %q", all)
	}
	exec(later)
	round() // the same things are still waiting: no reminder

	exec(addCheck)
	if err := s.Email(context.Background()); err != nil {
		t.Fatal(err)
	}
	for _, l := range p.sent {
		if strings.HasPrefix(l.to, "ada") && strings.Contains(l.body, "withdrawal") {
			t.Fatalf("an admin was told about withdrawals: %q", l.body)
		}
		if !strings.Contains(l.body, "2 checks are waiting") {
			t.Fatalf("said %q", l.body)
		}
	}
	if to, _ := p.take(); len(to) != 2 {
		t.Fatalf("wrote to %v", to)
	}
}

func TestAMailOutageDoesNotLoseTheAlert(t *testing.T) {
	s, _, p, exec := setup(t)
	ctx := context.Background()
	exec(addCheck)
	p.down = true
	if err := s.Email(ctx); err != nil {
		t.Fatal(err)
	}
	p.down = false
	if _ = s.Email(ctx); len(p.sent) != 0 {
		t.Fatal("tried again before 15 minutes")
	}
	exec(later)
	if err := s.Email(ctx); err != nil || len(p.sent) != 2 {
		t.Fatalf("%v, %d sent; want both", err, len(p.sent))
	}
}

func TestAlertsLeaveRoomForSignInCodes(t *testing.T) {
	s, _, p, exec := setup(t)
	exec(addCheck)
	exec(`INSERT INTO alert_emails (sent_at, recipients) VALUES (now() - interval '1 hour', $1)`, mailPerDay-1)
	if err := s.Email(context.Background()); err != nil || len(p.sent) != 0 {
		t.Fatalf("%v, %d sent over the daily limit", err, len(p.sent))
	}
	exec(`UPDATE alert_emails SET sent_at = now() - interval '25 hours'`)
	if err := s.Email(context.Background()); err != nil || len(p.sent) != 2 {
		t.Fatalf("%v, %d sent the next day, want 2", err, len(p.sent))
	}
}

// Without a Firebase key on the server a saved browser can't be reached, so its
// owner still gets the email.
func TestABrowserOnlyReplacesEmailWhenPushWorks(t *testing.T) {
	s, _, p, exec := setup(t)
	exec(`INSERT INTO device_tokens (token, user_id, platform) SELECT 'browser', id, 'web' FROM users WHERE email = 'sam@x.com'`)
	exec(addCheck)
	r, err := s.claim(context.Background())
	if err != nil || len(r.to) != 2 {
		t.Fatalf("push off: %v, %+v", err, r.to)
	}
	exec(later)
	s.push = push.New(nil, nil, &push.FCM{}) // on; claim sends nothing
	if r, err = s.claim(context.Background()); err != nil || len(r.to) != 1 || r.to[0].Email != "ada@x.com" {
		t.Fatalf("push on: %v, %+v", err, r.to)
	}
	if len(p.sent) != 0 {
		t.Fatal("claim sent mail")
	}
}

func TestWords(t *testing.T) {
	s := New(nil, push.New(nil, nil, nil), nil, "https://admin.example/")
	if _, body := s.words(1, 2); body != "1 check is waiting for review.\n2 withdrawals are waiting for approval.\n\nOpen the admin site: https://admin.example" {
		t.Fatalf("%q", body)
	}
}
