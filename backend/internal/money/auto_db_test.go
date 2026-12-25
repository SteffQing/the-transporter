package money

import (
	"context"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

// finished is a completed trip that took the given time (an hour was planned),
// with its driver's bank account saved and N1,000 owed to them.
func finished(t *testing.T, s *Service, pool *pgxpool.Pool, took time.Duration) (tripID, driver string) {
	t.Helper()
	ctx := context.Background()
	tripID, driver = dbtest.Trip(t, pool, "completed", time.Now().Add(-3*time.Hour))
	if _, err := pool.Exec(ctx, `UPDATE trips SET started_at = now() - $2::interval, completed_at = now() WHERE id = $1`, tripID, took); err != nil {
		t.Fatal(err)
	}
	addBank(t, s, pool, driver)
	tx, err := pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if err := s.owe(ctx, tx, "payout", driver, nil, &tripID, 100000, "payout:trip:"+tripID); err != nil {
		t.Fatal(err)
	}
	if err := tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	return tripID, driver
}

func status(t *testing.T, pool *pgxpool.Pool, user string) string {
	t.Helper()
	return dbtest.One[string](t, pool, `SELECT string_agg(status, ' ' ORDER BY id) FROM transfers WHERE user_id = $1`, user)
}

func withdraw(t *testing.T, s *Service, user string) {
	t.Helper()
	if _, err := s.Withdraw(context.Background(), user); err != nil {
		t.Fatal(err)
	}
}

func TestATripFinishedTooFastIsMarked(t *testing.T) {
	s, pool, _ := setup(t)
	for _, c := range []struct {
		took time.Duration
		fast bool
	}{{time.Minute, true}, {29 * time.Minute, true}, {31 * time.Minute, false}, {2 * time.Hour, false}} {
		_, driver := finished(t, s, pool, c.took)
		withdraw(t, s, driver)
		ws, err := s.Withdrawals(context.Background())
		if err != nil {
			t.Fatal(err)
		}
		for _, w := range ws {
			if i := w.Items[0]; w.UserID == driver && (i.TooFast != c.fast || *i.PlannedMin != 60 || *i.TookMin != int(c.took.Minutes())) {
				t.Errorf("a one hour trip done in %s: too fast %v, planned %d, took %d", c.took, i.TooFast, *i.PlannedMin, *i.TookMin)
			}
		}
	}
}

func TestAutomaticApproval(t *testing.T) {
	s, pool, bnk := setup(t)
	ctx := context.Background()
	admin := dbtest.User(t, pool, "Ada Admin")
	exec := func(sql string, args ...any) {
		t.Helper()
		if _, err := pool.Exec(ctx, sql, args...); err != nil {
			t.Fatal(err)
		}
	}
	set := func(auto bool) {
		t.Helper()
		if err := s.SetApproval(ctx, admin, auto); err != nil {
			t.Fatal(err)
		}
	}
	if a, err := s.Approval(ctx); err != nil || a.Auto || a.ChangedAt != nil {
		t.Fatalf("it starts as %+v, %v; want manual", a, err)
	}

	_, early := finished(t, s, pool, time.Hour)
	withdraw(t, s, early)
	set(true)
	set(true) // no change, so not logged again
	if a, _ := s.Approval(ctx); !a.Auto || a.ChangedBy != "Ada Admin" || a.ChangedAt == nil {
		t.Fatalf("after switching it on: %+v", a)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*)::int FROM activity WHERE action = 'payouts.approval' AND detail = 'auto'`); n != 1 {
		t.Fatalf("%d log entries, want 1", n)
	}
	if st := status(t, pool, early); st != "requested" {
		t.Fatalf("what was already waiting is %s; it still needs a person", st)
	}

	// An ordinary payout and a refund go by themselves.
	_, honest := finished(t, s, pool, time.Hour)
	owed(t, s, pool, honest, "refund:test:x", 5000)
	withdraw(t, s, honest)
	s.SendQueued(ctx)
	if st := status(t, pool, honest); st != "sent sent" || bnk.tries != 2 {
		t.Fatalf("honest driver's money: %s after %d bank calls", st, bnk.tries)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*)::int FROM transfers WHERE user_id = $1 AND approved_by IS NULL AND approved_at IS NOT NULL`, honest); n != 2 {
		t.Fatal("an automatic approval has a time but no person")
	}

	// These wait for a person. Only the doubtful part waits.
	_, fast := finished(t, s, pool, time.Minute)
	owed(t, s, pool, fast, "refund:test:y", 5000)
	withdraw(t, s, fast)
	if st := status(t, pool, fast); st != "requested queued" {
		t.Fatalf("a trip finished too fast, and a refund: %s", st)
	}
	_, blocked := finished(t, s, pool, time.Hour)
	exec(`INSERT INTO restrictions (user_id, kind, reason) VALUES ($1, 'suspension', 'x')`, blocked)
	withdraw(t, s, blocked)
	_, boss := finished(t, s, pool, time.Hour)
	exec(`UPDATE users SET admin_role = 'super_admin' WHERE id = $1`, boss)
	withdraw(t, s, boss)
	for who, id := range map[string]string{"suspended": blocked, "an admin": boss} {
		if st := status(t, pool, id); st != "requested" {
			t.Errorf("%s: %s, want requested", who, st)
		}
	}
	ws, err := s.Withdrawals(ctx)
	if err != nil {
		t.Fatal(err)
	}
	holds := map[string]string{}
	for _, w := range ws {
		holds[w.UserID] = w.Hold
	}
	if holds[blocked] != "restricted" || holds[boss] != "admin" || holds[fast] != "" {
		t.Errorf("reasons shown = %v", holds)
	}

	// Sent back once: asking again doesn't get round the admin.
	id := dbtest.One[int64](t, pool, `SELECT id FROM transfers WHERE user_id = $1`, early)
	if err := s.SendBack(ctx, admin, early, []int64{id}, "Which trip was this?"); err != nil {
		t.Fatal(err)
	}
	withdraw(t, s, early)
	if st := status(t, pool, early); st != "requested" {
		t.Errorf("sent back, then asked again: %s, want requested", st)
	}

	set(false)
	_, later := finished(t, s, pool, time.Hour)
	withdraw(t, s, later)
	if st := status(t, pool, later); st != "requested" {
		t.Errorf("after switching it off: %s", st)
	}
}

// answers is a bank whose replies the test decides.
type answers struct {
	*payment.Mock
	send  error
	state payment.TransferState
	refs  []string
}

func (a *answers) Transfer(_ context.Context, t payment.TransferRequest) (string, error) {
	a.refs = append(a.refs, t.Reference)
	return "bank-" + t.Reference, a.send
}
func (a *answers) TransferStatus(context.Context, string) (payment.TransferState, error) {
	return a.state, nil
}

func TestOnlyAFinalNoGetsANewReference(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	b := &answers{Mock: &payment.Mock{}}
	s.provider = b
	user := dbtest.User(t, pool, "Pat Passenger")
	addBank(t, s, pool, user)
	owed(t, s, pool, user, "refund:test:a", 50000)
	exec := func(sql string) {
		t.Helper()
		if _, err := pool.Exec(ctx, sql); err != nil {
			t.Fatal(err)
		}
	}
	due := func() { t.Helper(); exec(`UPDATE transfers SET next_attempt_at = now() - interval '1 second'`) }
	want := func(st string, refs ...string) {
		t.Helper()
		if got := status(t, pool, user); got != st || len(b.refs) != len(refs) || b.refs[len(b.refs)-1] != refs[len(refs)-1] {
			t.Fatalf("%s after references %v; want %s after %v", got, b.refs, st, refs)
		}
	}
	const first, second, third = "refund:test:a", "refund:test:a:again:1", "refund:test:a:again:2"
	exec(`UPDATE transfers SET status = 'queued', approved_at = now()`)

	b.send = payment.ErrTransferPending
	s.SendQueued(ctx)
	want("pending", first)

	// Not found yet, and too soon to ask at all: it stays pending.
	b.state = payment.TransferNotFound
	s.checkPending(ctx)
	due()
	s.checkPending(ctx)
	want("pending", first)

	// Still not found after an hour: it never arrived, so the same reference is safe.
	exec(`UPDATE transfers SET pending_at = now() - interval '2 hours'`)
	due()
	s.checkPending(ctx)
	want("failed", first)
	due()
	s.SendQueued(ctx)
	want("pending", first, first)

	// The bank says it failed: the next try is a new transfer to them.
	b.state = payment.TransferFailed
	due()
	s.checkPending(ctx)
	want("failed", first, first)
	b.send = payment.ErrTransferRefused
	due()
	s.SendQueued(ctx)
	want("failed", first, first, second)
	b.send = nil
	due()
	s.SendQueued(ctx)
	want("sent", first, first, second, third)

	// It came back. We ask before sending anything again.
	if err := s.reversed(ctx, "bank-"+third); err != nil {
		t.Fatal(err)
	}
	s.SendQueued(ctx)
	want("pending", first, first, second, third)
	b.state = payment.TransferSent
	s.checkPending(ctx)
	want("sent", first, first, second, third)
}
