package money

import (
	"context"
	"errors"
	"testing"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

const testKey = "ZGV2LW9ubHktaW5zZWN1cmUtZGF0YS1rZXktMzJieSE=" // 32 bytes, tests only

// fakeBookings confirms an approved booking, as the trip service does.
type fakeBookings struct{}

func (fakeBookings) ConfirmPaid(ctx context.Context, tx pgx.Tx, id string) (bool, error) {
	tag, err := tx.Exec(ctx, `UPDATE bookings SET status = 'confirmed', paid_at = now() WHERE id = $1 AND status = 'approved'`, id)
	return tag.RowsAffected() == 1, err
}
func (fakeBookings) Paid(context.Context, string) {}

// bank is the mock provider with a switch to make transfers fail.
type bank struct {
	*payment.Mock
	down  bool
	tries int
}

func (b *bank) Transfer(ctx context.Context, t payment.TransferRequest) (string, error) {
	b.tries++
	if b.down {
		return "", errors.New("bank is down")
	}
	return b.Mock.Transfer(ctx, t)
}

func setup(t *testing.T) (*Service, *pgxpool.Pool, *bank) {
	t.Helper()
	pool := dbtest.New(t)
	box, err := secret.New(testKey)
	if err != nil {
		t.Fatal(err)
	}
	b := &bank{Mock: &payment.Mock{}}
	s := NewService(pool, b, box, pricing.Rates{CommissionPct: 15, MaxKoboPerKm: 15000})
	s.SetBookings(fakeBookings{})
	return s, pool, b
}

// approved returns an approved N1,000 booking with an open payment.
func approved(t *testing.T, pool *pgxpool.Pool) (dbtest.Booking, int64, string) {
	t.Helper()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	b := dbtest.AddBooking(t, pool, tripID, "approved")
	id, acct := dbtest.AddPayment(t, pool, b, "awaiting")
	return b, id, acct
}

func refunds(t *testing.T, pool *pgxpool.Pool, bookingID string) (count int, total int64) {
	t.Helper()
	err := pool.QueryRow(context.Background(), `SELECT count(*), COALESCE(SUM(amount_kobo), 0)::bigint FROM transfers
		WHERE kind = 'refund' AND booking_id = $1`, bookingID).Scan(&count, &total)
	if err != nil {
		t.Fatal(err)
	}
	return
}

func paymentState(t *testing.T, pool *pgxpool.Pool, id int64) (status string, received int64) {
	t.Helper()
	if err := pool.QueryRow(context.Background(), `SELECT status, received_kobo FROM payments WHERE id = $1`, id).Scan(&status, &received); err != nil {
		t.Fatal(err)
	}
	return
}

// The bug this guards against: the status check found a transfer, then the
// bank's webhook for the same transfer arrived and was counted again.
func TestSameTransferSeenByStatusCheckAndWebhookCountsOnce(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	b, id, acct := approved(t, pool)

	if err := s.statusCheck(ctx, id, 100000); err != nil {
		t.Fatal(err)
	}
	if st, got := paymentState(t, pool, id); st != "paid" || got != 100000 {
		t.Fatalf("after status check: %s %d, want paid 100000", st, got)
	}
	if err := s.Deposit(ctx, payment.Deposit{TxnID: "K1", AccountNumber: acct, AmountKobo: 100000}); err != nil {
		t.Fatal(err)
	}
	if n, total := refunds(t, pool, b.ID); n != 0 {
		t.Fatalf("late webhook for money already counted queued %d refund(s) worth %d", n, total)
	}
	if st := dbtest.One[string](t, pool, `SELECT status FROM bookings WHERE id = $1`, b.ID); st != "confirmed" {
		t.Fatalf("booking is %s, want confirmed", st)
	}
}

func TestHalfPaidSeenTwiceDoesNotConfirm(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	b, id, acct := approved(t, pool)

	// Webhook first, then a status check reporting the same N500; and the reverse order for a second half.
	if err := s.Deposit(ctx, payment.Deposit{TxnID: "K1", AccountNumber: acct, AmountKobo: 50000}); err != nil {
		t.Fatal(err)
	}
	if err := s.statusCheck(ctx, id, 50000); err != nil {
		t.Fatal(err)
	}
	if st, got := paymentState(t, pool, id); st != "awaiting" || got != 50000 {
		t.Fatalf("half paid: %s %d, want awaiting 50000", st, got)
	}
	if err := s.statusCheck(ctx, id, 100000); err != nil {
		t.Fatal(err)
	}
	if err := s.Deposit(ctx, payment.Deposit{TxnID: "K2", AccountNumber: acct, AmountKobo: 50000}); err != nil {
		t.Fatal(err)
	}
	if st, got := paymentState(t, pool, id); st != "paid" || got != 100000 {
		t.Fatalf("fully paid: %s %d, want paid 100000", st, got)
	}
	if n, _ := refunds(t, pool, b.ID); n != 0 {
		t.Fatalf("exact payment queued %d refund(s)", n)
	}
}

func TestOverpaymentAndLateMoneyAreRefundedOnce(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	b, id, acct := approved(t, pool)

	if err := s.Deposit(ctx, payment.Deposit{TxnID: "K1", AccountNumber: acct, AmountKobo: 120000}); err != nil {
		t.Fatal(err)
	}
	if n, total := refunds(t, pool, b.ID); n != 1 || total != 20000 {
		t.Fatalf("overpayment: %d refund(s) worth %d, want 1 worth 20000", n, total)
	}
	// A second transfer after the booking is paid goes straight back, once,
	// however many times the webhook or the status check report it.
	late := payment.Deposit{TxnID: "K2", AccountNumber: acct, AmountKobo: 30000}
	for range 2 {
		if err := s.Deposit(ctx, late); err != nil {
			t.Fatal(err)
		}
	}
	if err := s.statusCheck(ctx, id, 150000); err != nil {
		t.Fatal(err)
	}
	if n, total := refunds(t, pool, b.ID); n != 2 || total != 50000 {
		t.Fatalf("late money: %d refund(s) worth %d, want 2 worth 50000", n, total)
	}
}

func TestMoneyForAnEndedBookingIsRefundedInFull(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	b, id, acct := approved(t, pool)

	if err := s.Deposit(ctx, payment.Deposit{TxnID: "K1", AccountNumber: acct, AmountKobo: 40000}); err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `UPDATE bookings SET status = 'released' WHERE id = $1`, b.ID); err != nil {
		t.Fatal(err)
	}
	if err := s.closeEnded(ctx); err != nil {
		t.Fatal(err)
	}
	if n, total := refunds(t, pool, b.ID); n != 1 || total != 40000 {
		t.Fatalf("closing: %d refund(s) worth %d, want 1 worth 40000", n, total)
	}
	// The rest lands after the seat was released: that goes back too.
	if err := s.Deposit(ctx, payment.Deposit{TxnID: "K2", AccountNumber: acct, AmountKobo: 60000}); err != nil {
		t.Fatal(err)
	}
	if n, total := refunds(t, pool, b.ID); n != 2 || total != 100000 {
		t.Fatalf("after late transfer: %d refund(s) worth %d, want 2 worth 100000", n, total)
	}
	if st, _ := paymentState(t, pool, id); st != "closed" {
		t.Fatalf("payment is %s, want closed", st)
	}
}

// The bug this guards against: a failed transfer was retried straight away,
// using all its attempts within seconds of a bank outage starting.
func TestFailedTransferWaitsBeforeRetrying(t *testing.T) {
	s, pool, bnk := setup(t)
	ctx := context.Background()
	user := dbtest.User(t, pool, "Pat Passenger")
	if _, err := pool.Exec(ctx, `INSERT INTO bank_accounts (user_id, bank_code, bank_name, account_number, last4, account_name)
		VALUES ($1, '999', 'Mock Bank', $2, '6789', 'PAT PASSENGER')`, user, "0123456789"); err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO transfers (kind, user_id, amount_kobo, reference, status, approved_at) VALUES ('refund', $1, 50000, 'refund:test:1', 'queued', now())`, user); err != nil {
		t.Fatal(err)
	}
	state := func() (string, int, time.Time) {
		var st string
		var attempts int
		var next time.Time
		if err := pool.QueryRow(ctx, `SELECT status, attempts, next_attempt_at FROM transfers WHERE reference = 'refund:test:1'`).Scan(&st, &attempts, &next); err != nil {
			t.Fatal(err)
		}
		return st, attempts, next
	}

	bnk.down = true
	s.SendQueued(ctx)
	s.SendQueued(ctx)
	st, attempts, next := state()
	if st != "failed" || attempts != 1 || bnk.tries != 1 {
		t.Fatalf("during the outage: status %s, attempts %d, bank calls %d; want failed, 1, 1", st, attempts, bnk.tries)
	}
	if wait := time.Until(next); wait < 30*time.Second || wait > 2*time.Minute {
		t.Fatalf("next try in %s, want about a minute", wait)
	}

	// The bank is back and the wait is over.
	bnk.down = false
	if _, err := pool.Exec(ctx, `UPDATE transfers SET next_attempt_at = now() - interval '1 second'`); err != nil {
		t.Fatal(err)
	}
	s.SendQueued(ctx)
	if st, attempts, _ := state(); st != "sent" || attempts != 2 {
		t.Fatalf("after the outage: status %s, attempts %d; want sent, 2", st, attempts)
	}
}

// addBank saves an account without the bank's name check.
func addBank(t *testing.T, s *Service, pool *pgxpool.Pool, user string) {
	t.Helper()
	if _, err := pool.Exec(context.Background(), `INSERT INTO bank_accounts (user_id, bank_code, bank_name, account_number, last4, account_name)
		VALUES ($1, '999', 'Mock Bank', $2, '6789', 'PAT PASSENGER')`, user, "0123456789"); err != nil {
		t.Fatal(err)
	}
}

func owed(t *testing.T, s *Service, pool *pgxpool.Pool, user, ref string, kobo int64) {
	t.Helper()
	tx, err := pool.Begin(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if err := s.owe(context.Background(), tx, "refund", user, nil, nil, kobo, ref); err != nil {
		t.Fatal(err)
	}
	if err := tx.Commit(context.Background()); err != nil {
		t.Fatal(err)
	}
}

func errCode(err error) string {
	var e *httpx.Error
	if errors.As(err, &e) {
		return e.Code
	}
	return ""
}

func TestMoneyWaitsUntilItIsWithdrawn(t *testing.T) {
	s, pool, bnk := setup(t)
	ctx := context.Background()
	user, other := dbtest.User(t, pool, "Pat Passenger"), dbtest.User(t, pool, "Ola Other")
	owed(t, s, pool, user, "refund:test:a", 50000)
	owed(t, s, pool, user, "refund:test:b", 25000)
	owed(t, s, pool, other, "refund:test:c", 90000)

	if _, err := s.Withdraw(ctx, user); errCode(err) != "bank_account_required" {
		t.Fatalf("withdraw without a bank account: %v", err)
	}
	addBank(t, s, pool, user)
	addBank(t, s, pool, other)
	s.SendQueued(ctx)
	if bnk.tries != 0 {
		t.Fatal("money left before anyone asked for it")
	}

	total, err := s.Withdraw(ctx, user)
	if err != nil || total != 75000 {
		t.Fatalf("withdraw = %d, %v; want 75000", total, err)
	}
	if _, err := s.Withdraw(ctx, user); errCode(err) != "nothing_to_withdraw" {
		t.Fatalf("second withdraw: %v", err)
	}
	s.SendQueued(ctx)
	if bnk.tries != 0 {
		t.Fatal("money left before an admin approved it")
	}

	ws, err := s.Withdrawals(ctx)
	if err != nil || len(ws) != 1 || ws[0].UserID != user || ws[0].TotalKobo != 75000 || len(ws[0].Items) != 2 {
		t.Fatalf("waiting for review = %+v, %v; want Pat's two refunds", ws, err)
	}
	ids := []int64{ws[0].Items[0].ID, ws[0].Items[1].ID}
	admin := dbtest.User(t, pool, "Ada Admin")
	if err := s.Approve(ctx, admin, user, ids, *ws[0].AccountUpdatedAt); err != nil {
		t.Fatal(err)
	}
	if err := s.Approve(ctx, admin, user, ids, *ws[0].AccountUpdatedAt); errCode(err) != "withdrawal_changed" {
		t.Fatalf("approving twice: %v", err)
	}
	s.SendQueued(ctx)
	s.SendQueued(ctx)
	if bnk.tries != 2 {
		t.Fatalf("the bank was asked %d times, want once per transfer", bnk.tries)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM transfers WHERE user_id = $1 AND status = 'sent'`, user); n != 2 {
		t.Fatalf("%d sent, want 2", n)
	}
	if st := dbtest.One[string](t, pool, `SELECT status FROM transfers WHERE user_id = $1`, other); st != "ready" {
		t.Fatalf("someone else's money is %s, want ready", st)
	}
}

func TestApprovalIsForTheAccountTheAdminSaw(t *testing.T) {
	s, pool, bnk := setup(t)
	ctx := context.Background()
	user, admin := dbtest.User(t, pool, "Pat Passenger"), dbtest.User(t, pool, "Ada Admin")
	addBank(t, s, pool, user)
	owed(t, s, pool, user, "refund:test:a", 50000)
	if _, err := s.Withdraw(ctx, user); err != nil {
		t.Fatal(err)
	}
	ws, err := s.Withdrawals(ctx)
	if err != nil || len(ws) != 1 {
		t.Fatalf("waiting = %+v, %v", ws, err)
	}
	if n := ws[0].AccountNumber; n == nil || *n != "0123456789" {
		t.Fatalf("the admin should see the whole account number, got %v", n)
	}
	ids := []int64{ws[0].Items[0].ID}
	if _, err := pool.Exec(ctx, `UPDATE bank_accounts SET last4 = '0000', updated_at = now() + interval '1 second' WHERE user_id = $1`, user); err != nil {
		t.Fatal(err)
	}
	if err := s.Approve(ctx, admin, user, ids, *ws[0].AccountUpdatedAt); errCode(err) != "withdrawal_changed" {
		t.Fatalf("approving after the account changed: %v", err)
	}
	if err := s.Approve(ctx, user, user, ids, time.Now()); err == nil {
		t.Fatal("people can't approve their own withdrawal")
	}

	// Sent back with a reason: still theirs, and they can ask again.
	if err := s.SendBack(ctx, admin, user, ids, " "); err == nil {
		t.Fatal("sending back needs a reason")
	}
	if err := s.SendBack(ctx, admin, user, ids, "Use an account in your own name."); err != nil {
		t.Fatal(err)
	}
	mine, err := s.MyTransfers(ctx, user)
	if err != nil || mine[0].Status != "ready" || mine[0].Note == nil || *mine[0].Note != "Use an account in your own name." {
		t.Fatalf("after sending back: %+v, %v", mine, err)
	}
	if n, err := s.Withdraw(ctx, user); err != nil || n != 50000 {
		t.Fatalf("asking again = %d, %v", n, err)
	}
	if mine, _ = s.MyTransfers(ctx, user); mine[0].Status != "requested" || mine[0].Note != nil {
		t.Fatalf("after asking again: %+v", mine[0])
	}
	s.SendQueued(ctx)
	if bnk.tries != 0 {
		t.Fatal("money left without an approval")
	}
}

func TestTwoWithdrawalsAtOnceSendTheMoneyOnce(t *testing.T) {
	s, pool, _ := setup(t)
	user := dbtest.User(t, pool, "Pat Passenger")
	addBank(t, s, pool, user)
	owed(t, s, pool, user, "refund:test:a", 50000)
	totals := make(chan int64, 8)
	for range 8 {
		go func() {
			n, _ := s.Withdraw(context.Background(), user)
			totals <- n
		}()
	}
	var sum int64
	for range 8 {
		sum += <-totals
	}
	if sum != 50000 {
		t.Fatalf("withdrawn %d in total, want 50000", sum)
	}
}

func TestNextTryGrowsThenHolds(t *testing.T) {
	now := time.Now()
	prev := time.Duration(0)
	for failures := 1; failures < MaxAttempts; failures++ {
		wait := nextTry(now, failures).Sub(now)
		if wait <= prev {
			t.Fatalf("wait after %d failures (%s) should be longer than after %d (%s)", failures, wait, failures-1, prev)
		}
		prev = wait
	}
	if got := nextTry(now, 99).Sub(now); got != retryAfter[len(retryAfter)-1] {
		t.Fatalf("wait after many failures = %s, want the longest step", got)
	}
}

func TestOldAccountNumbersAreUnlocked(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	user, broken := dbtest.User(t, pool, "Pat Passenger"), dbtest.User(t, pool, "Ola Other")
	enc, err := s.box.Seal("0123456789")
	if err != nil {
		t.Fatal(err)
	}
	for id, sealed := range map[string][]byte{user: enc, broken: []byte("not something we sealed, so it stays")} {
		if _, err := pool.Exec(ctx, `INSERT INTO bank_accounts (user_id, bank_code, bank_name, account_enc, last4, account_name)
			VALUES ($1, '999', 'Mock Bank', $2, '6789', 'SOMEONE')`, id, sealed); err != nil {
			t.Fatal(err)
		}
	}
	for range 2 { // running it again changes nothing
		if err := s.UnlockAccounts(ctx); err != nil {
			t.Fatal(err)
		}
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM bank_accounts WHERE account_number = '0123456789' AND account_enc IS NULL`); n != 1 {
		t.Fatalf("%d unlocked, want 1", n)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM bank_accounts WHERE account_number IS NULL AND account_enc IS NOT NULL`); n != 1 {
		t.Fatal("the unreadable one should be left alone")
	}
}
