// Package money moves naira without wallets.
//
//	collect  approved booking -> a one-off account for the booking amount, open until pay_by
//	confirm  transfers into it add up; once they reach the amount the booking is confirmed
//	         (anything over is owed back straight away)
//	close    booking released or cancelled before it was fully paid -> account closed,
//	         whatever arrived is refunded
//	refund   paid booking cancelled -> owed to the passenger
//	payout   trip completed -> one amount owed to the driver for all its bookings, minus commission
//	withdraw the person asks for what they are owed -> it waits for approval
//	approve  an admin says yes, or the server does (auto.go) -> transfers to the person's bank account
//
// Nothing leaves by itself. A refund or payout is written inside the same
// transaction that changes the booking and waits as "ready" until the person
// withdraws it, which needs a bank account in their own name. An admin approves
// every withdrawal (review.go) unless automatic approval is on (auto.go). Only an
// approved one is sent, by a worker, so a bank outage never loses or doubles a payment.
package money

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"strings"
	"time"
	"unicode"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

// Bookings is the part of the trip service money needs when a payment lands.
type Bookings interface {
	// ConfirmPaid moves an approved booking to confirmed inside tx. It returns
	// false (and no error) if the booking can no longer take the payment
	// (released, cancelled), in which case we refund it.
	ConfirmPaid(ctx context.Context, tx pgx.Tx, bookingID string) (bool, error)
	// Paid runs after the transaction commits (notifications).
	Paid(ctx context.Context, bookingID string)
}

type Service struct {
	pool     *pgxpool.Pool
	provider payment.Provider
	box      *secret.Box
	bookings Bookings
	notify   Notifier
	alerts   Alerts
}

// UnlockAccounts turns account numbers that were saved encrypted into plain
// ones. Run it when the server starts; once they are done it finds nothing.
func (s *Service) UnlockAccounts(ctx context.Context) error {
	rows, err := s.pool.Query(ctx, `SELECT user_id::text, account_enc FROM bank_accounts WHERE account_number IS NULL AND account_enc IS NOT NULL`)
	if err != nil {
		return err
	}
	type locked struct {
		UserID string
		Enc    []byte
	}
	list, err := pgx.CollectRows(rows, pgx.RowToStructByPos[locked])
	if err != nil {
		return err
	}
	for _, l := range list {
		number, err := s.box.Open(l.Enc)
		if err != nil {
			slog.Error("money: a saved account number can't be read; they need to add it again", "user", l.UserID, "err", err)
			continue
		}
		// updated_at stays: it is the same account, so approvals still stand.
		if _, err := s.pool.Exec(ctx, `UPDATE bank_accounts SET account_number = $2, account_enc = NULL WHERE user_id = $1 AND account_enc = $3`, l.UserID, number, l.Enc); err != nil {
			return err
		}
	}
	return nil
}

func NewService(pool *pgxpool.Pool, p payment.Provider, box *secret.Box) *Service {
	return &Service{pool: pool, provider: p, box: box}
}

// SetBookings breaks the trip <-> money import cycle: main wires it.
func (s *Service) SetBookings(b Bookings) { s.bookings = b }

// Notifier tells a person their money moved. Optional.
type Notifier interface {
	Send(userID, eventType string, data any)
}

func (s *Service) SetNotifier(n Notifier) { s.notify = n }

// Alerts tells super admins that a withdrawal is waiting for them. Optional.
type Alerts interface{ WithdrawalWaiting() }

func (s *Service) SetAlerts(a Alerts) { s.alerts = a }

func (s *Service) waiting() {
	if s.alerts != nil {
		s.alerts.WithdrawalWaiting()
	}
}

func (s *Service) tell(userID, event string) {
	if s.notify != nil {
		s.notify.Send(userID, event, map[string]string{})
	}
}

// ---------- bank accounts ----------

type BankAccount struct {
	BankCode    string    `json:"bank_code"`
	BankName    string    `json:"bank_name"`
	Last4       string    `json:"last4"`
	AccountName string    `json:"account_name"`
	UpdatedAt   time.Time `json:"updated_at"`
}

func (s *Service) Banks(ctx context.Context) ([]payment.Bank, error) { return s.provider.Banks(ctx) }

func (s *Service) BankAccount(ctx context.Context, userID string) (*BankAccount, error) {
	var b BankAccount
	err := s.pool.QueryRow(ctx, `SELECT bank_code, bank_name, last4, account_name, updated_at FROM bank_accounts WHERE user_id = $1`, userID).
		Scan(&b.BankCode, &b.BankName, &b.Last4, &b.AccountName, &b.UpdatedAt)
	if db.IsNoRows(err) {
		return nil, nil
	}
	return &b, err
}

// SetBankAccount runs the bank's name enquiry and only accepts an account in
// the person's own name, so a stolen login can't redirect refunds or payouts.
// Optional: set from the app's settings page whenever the person likes.
func (s *Service) SetBankAccount(ctx context.Context, userID, bankCode, acct string) (BankAccount, error) {
	acct = strings.TrimSpace(acct)
	if len(acct) != 10 || strings.Trim(acct, "0123456789") != "" {
		return BankAccount{}, httpx.BadRequest("account number must be 10 digits")
	}
	banks, err := s.provider.Banks(ctx)
	if err != nil {
		return BankAccount{}, err
	}
	var bankName string
	for _, b := range banks {
		if b.Code == bankCode {
			bankName = b.Name
		}
	}
	if bankName == "" {
		return BankAccount{}, httpx.BadRequest("choose a bank from the list")
	}
	var fullName string
	if err := s.pool.QueryRow(ctx, `SELECT full_name FROM users WHERE id = $1`, userID).Scan(&fullName); err != nil {
		return BankAccount{}, err
	}
	if strings.TrimSpace(fullName) == "" {
		return BankAccount{}, httpx.BadRequest("add your full name first")
	}
	holder, err := s.provider.ResolveAccount(ctx, bankCode, acct)
	if err == payment.ErrAccountNotFound {
		return BankAccount{}, httpx.BadRequest("that account number wasn't found at " + bankName)
	}
	if err != nil {
		return BankAccount{}, err
	}
	if !NamesMatch(fullName, holder) {
		return BankAccount{}, &httpx.Error{Status: http.StatusUnprocessableEntity, Code: "name_mismatch",
			Message: "this account is in the name " + holder + ". Use an account in your own name."}
	}
	// Saving an account sends nothing: the person withdraws when they want to.
	left := 0
	err = db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if _, err := tx.Exec(ctx, `INSERT INTO bank_accounts (user_id, bank_code, bank_name, account_number, last4, account_name)
			VALUES ($1, $2, $3, $4, $5, $6)
			ON CONFLICT (user_id) DO UPDATE SET bank_code = EXCLUDED.bank_code, bank_name = EXCLUDED.bank_name,
				account_number = EXCLUDED.account_number, account_enc = NULL, last4 = EXCLUDED.last4, account_name = EXCLUDED.account_name, updated_at = now()`,
			userID, bankCode, bankName, acct, acct[6:], holder); err != nil {
			return err
		}
		// Approval was for the old account. Anything not with the bank yet is checked again.
		rows, err := tx.Query(ctx, `UPDATE transfers SET status = 'requested', approved_at = NULL, approved_by = NULL, attempts = 0, alerted_at = NULL
			WHERE user_id = $1 AND status IN ('queued', 'failed') RETURNING id`, userID)
		if err != nil {
			return err
		}
		ids, err := pgx.CollectRows(rows, pgx.RowTo[int64])
		if err != nil || len(ids) == 0 {
			return err
		}
		left, err = s.autoApprove(ctx, tx, userID, ids)
		return err
	})
	if err != nil {
		return BankAccount{}, err
	}
	if left > 0 {
		s.waiting()
	}
	b, err := s.BankAccount(ctx, userID)
	if err != nil || b == nil {
		return BankAccount{}, err
	}
	return *b, nil
}

// NamesMatch is lenient about order, case and middle names, strict about
// identity: at least two of the person's names must appear on the account
// (or their only name, if they gave one).
func NamesMatch(person, holder string) bool {
	words := func(s string) []string {
		return strings.FieldsFunc(strings.ToUpper(s), func(r rune) bool { return !unicode.IsLetter(r) })
	}
	have := map[string]bool{}
	for _, w := range words(holder) {
		have[w] = true
	}
	want := words(person)
	hits := 0
	for _, w := range want {
		if len(w) > 1 && have[w] {
			hits++
		}
	}
	need := 2
	if len(want) < 2 {
		need = len(want)
	}
	return need > 0 && hits >= need
}

// ---------- collecting ----------

// Collection returns the account a passenger pays into for a booking,
// creating it the first time. Call it only for an approved booking.
func (s *Service) Collection(ctx context.Context, bookingID string, amount int64, payBy time.Time, label string) (payment.CollectionAccount, error) {
	var c payment.CollectionAccount
	err := s.pool.QueryRow(ctx, `SELECT provider, account_number, account_name, bank_name, amount_kobo, received_kobo, expires_at
		FROM payments WHERE booking_id = $1`, bookingID).
		Scan(&c.Provider, &c.AccountNumber, &c.AccountName, &c.BankName, &c.AmountKobo, &c.ReceivedKobo, &c.ExpiresAt)
	if err == nil {
		return c, nil
	}
	if !db.IsNoRows(err) {
		return c, err
	}
	c, err = s.provider.CreateCollection(ctx, "booking:"+bookingID, label, amount, payBy)
	if err != nil {
		return c, err
	}
	_, err = s.pool.Exec(ctx, `INSERT INTO payments (booking_id, provider, provider_ref, account_number, account_name, bank_name, amount_kobo, expires_at)
		VALUES ($1, $2, $3, $4, $5, $6, $7, $8) ON CONFLICT DO NOTHING`,
		bookingID, c.Provider, c.ProviderRef, c.AccountNumber, c.AccountName, c.BankName, amount, payBy)
	if err != nil {
		return c, err
	}
	// Two taps at once: whichever insert won is the account to show.
	return s.Collection(ctx, bookingID, amount, payBy, label)
}

// HandleWebhook records deposits the bank reports. Safe to receive the same
// webhook twice (receipts are unique by the bank's transaction reference).
func (s *Service) HandleWebhook(r *http.Request) error {
	hook, err := s.provider.ParseWebhook(r)
	if errors.Is(err, payment.ErrBadWebhook) {
		return &httpx.Error{Status: http.StatusUnauthorized, Code: "unauthorized", Message: "bad webhook credentials"}
	}
	if err != nil {
		return httpx.BadRequest("invalid webhook: " + err.Error())
	}
	for _, d := range hook.Deposits {
		if err := s.Deposit(r.Context(), d); err != nil {
			return err
		}
	}
	for _, ref := range hook.Reversed {
		if err := s.reversed(r.Context(), ref); err != nil {
			return err
		}
	}
	return nil
}

// reversed reopens a sent transfer the bank says came back. The notification
// alone doesn't send money again: the status check decides that.
func (s *Service) reversed(ctx context.Context, providerRef string) error {
	tag, err := s.pool.Exec(ctx, `UPDATE transfers SET status = 'pending', pending_at = now(), next_attempt_at = now(), sent_at = NULL,
		last_error = 'the bank reported a reversal' WHERE provider_ref = $1 AND status = 'sent'`, providerRef)
	if err == nil {
		slog.Warn("bank reported a reversal", "ref", providerRef, "matched", tag.RowsAffected())
	}
	return err
}

// How much a payment has received is learned two ways: webhooks (one
// receipt per inbound transfer) and the status check (the account's running
// total, kept in payments.tsq_kobo). Both describe the same money, so the
// amount that counts is the larger of the two totals, never their sum.
// payments.received_kobo is how much of that has been dealt with so far.

// Deposit records one inbound transfer reported by a webhook, then settles
// the payment.
func (s *Service) Deposit(ctx context.Context, d payment.Deposit) error {
	var confirmedBooking string
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var id int64
		// Match by our own creation reference when the bank echoes it back.
		// Otherwise by account number, but only the open payment on it (Kuda
		// reuses expired numbers; the unique index allows one open payment per
		// number), falling back to the latest one so late money is refunded.
		err := tx.QueryRow(ctx, `SELECT p.id FROM payments p
			WHERE ($2 <> '' AND p.provider_ref = $2) OR p.account_number = $1
			ORDER BY ($2 <> '' AND p.provider_ref = $2) DESC, (p.status = 'awaiting') DESC, p.created_at DESC
			LIMIT 1 FOR UPDATE OF p`, d.AccountNumber, d.ClientRef).Scan(&id)
		if db.IsNoRows(err) {
			slog.Warn("deposit to unknown account", "account", d.AccountNumber, "txn", d.TxnID)
			return nil
		}
		if err != nil {
			return err
		}
		tag, err := tx.Exec(ctx, `INSERT INTO payment_receipts (payment_id, txn_id, amount_kobo) VALUES ($1, $2, $3)
			ON CONFLICT (txn_id) DO NOTHING`, id, d.TxnID, d.AmountKobo)
		if err != nil {
			return err
		}
		if tag.RowsAffected() == 0 {
			return nil // duplicate webhook
		}
		confirmedBooking, err = s.settle(ctx, tx, id)
		return err
	})
	if err == nil && confirmedBooking != "" {
		s.bookings.Paid(ctx, confirmedBooking)
	}
	return err
}

// statusCheck records the running total the bank reported for a payment,
// then settles it. A total lower than one already seen is ignored.
func (s *Service) statusCheck(ctx context.Context, paymentID, totalKobo int64) error {
	var confirmedBooking string
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if _, err := tx.Exec(ctx, `UPDATE payments SET tsq_kobo = GREATEST(tsq_kobo, $2) WHERE id = $1`, paymentID, totalKobo); err != nil {
			return err
		}
		var err error
		confirmedBooking, err = s.settle(ctx, tx, paymentID)
		return err
	})
	if err == nil && confirmedBooking != "" {
		s.bookings.Paid(ctx, confirmedBooking)
	}
	return err
}

// settle deals with money a payment has received but not yet handled. It
// returns the booking id if this confirmed the booking.
//   - open payment: short of the amount, it stays open; reaching it confirms
//     the booking and refunds anything over
//   - booking ended while the money was on its way: closed, all of it refunded
//   - payment already paid or closed (late money, or a second payment): the
//     new money is refunded
func (s *Service) settle(ctx context.Context, tx pgx.Tx, paymentID int64) (string, error) {
	var amount, handled, total int64
	var bookingID, status, passengerID string
	err := tx.QueryRow(ctx, `SELECT p.booking_id, p.amount_kobo, p.received_kobo, p.status, b.passenger_id,
			GREATEST(p.tsq_kobo, COALESCE((SELECT SUM(r.amount_kobo) FROM payment_receipts r WHERE r.payment_id = p.id), 0))::bigint
		FROM payments p JOIN bookings b ON b.id = p.booking_id
		WHERE p.id = $1 FOR UPDATE OF p`, paymentID).
		Scan(&bookingID, &amount, &handled, &status, &passengerID, &total)
	if err != nil {
		return "", err
	}
	if total <= handled {
		return "", nil // nothing new (the webhook and the status check reported the same transfer)
	}
	if status != "awaiting" {
		if _, err := tx.Exec(ctx, `UPDATE payments SET received_kobo = $2 WHERE id = $1`, paymentID, total); err != nil {
			return "", err
		}
		// The total only grows, so it makes each extra refund's reference unique.
		return "", s.owe(ctx, tx, "refund", passengerID, &bookingID, nil, total-handled, fmt.Sprintf("refund:extra:%d:%d", paymentID, total))
	}
	if total < amount {
		_, err := tx.Exec(ctx, `UPDATE payments SET received_kobo = $2 WHERE id = $1`, paymentID, total)
		return "", err
	}
	confirmed, err := s.bookings.ConfirmPaid(ctx, tx, bookingID)
	if err != nil {
		return "", err
	}
	if !confirmed {
		// Booking ended while the money was on its way: close and return it all.
		if _, err := tx.Exec(ctx, `UPDATE payments SET received_kobo = $2, status = 'closed', closed_at = now() WHERE id = $1`, paymentID, total); err != nil {
			return "", err
		}
		return "", s.owe(ctx, tx, "refund", passengerID, &bookingID, nil, total, "refund:booking:"+bookingID)
	}
	if _, err := tx.Exec(ctx, `UPDATE payments SET received_kobo = $2, status = 'paid', paid_at = now() WHERE id = $1`, paymentID, total); err != nil {
		return "", err
	}
	if total > amount {
		if err := s.owe(ctx, tx, "refund", passengerID, &bookingID, nil, total-amount, "refund:excess:"+bookingID); err != nil {
			return "", err
		}
	}
	return bookingID, nil
}

// closeEnded closes open payments whose booking is no longer waiting for
// payment (released, cancelled, expired) and refunds whatever arrived.
func (s *Service) closeEnded(ctx context.Context) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		rows, err := tx.Query(ctx, `UPDATE payments p SET status = 'closed', closed_at = now()
			FROM bookings b WHERE b.id = p.booking_id AND p.status = 'awaiting' AND b.status <> 'approved'
			RETURNING p.booking_id, b.passenger_id, p.received_kobo`)
		if err != nil {
			return err
		}
		type closed struct {
			booking, passenger string
			received           int64
		}
		var cs []closed
		for rows.Next() {
			var c closed
			if err := rows.Scan(&c.booking, &c.passenger, &c.received); err != nil {
				rows.Close()
				return err
			}
			cs = append(cs, c)
		}
		rows.Close()
		if err := rows.Err(); err != nil {
			return err
		}
		for _, c := range cs {
			if c.received > 0 {
				if err := s.owe(ctx, tx, "refund", c.passenger, &c.booking, nil, c.received, "refund:booking:"+c.booking); err != nil {
					return err
				}
			}
		}
		return nil
	})
}

// reconcile asks the bank about open payments (at most every 2 minutes
// each) and applies anything that arrived without a webhook.
func (s *Service) reconcile(ctx context.Context) {
	rows, err := s.pool.Query(ctx, `UPDATE payments SET checked_at = now()
		WHERE id IN (SELECT id FROM payments WHERE status = 'awaiting'
			AND (checked_at IS NULL OR checked_at < now() - interval '2 minutes') ORDER BY created_at LIMIT 20)
		RETURNING id, provider_ref, account_number, tsq_kobo`)
	if err != nil {
		slog.Error("reconcile", "err", err)
		return
	}
	type open struct {
		id        int64
		ref, acct string
		seen      int64
	}
	var os_ []open
	for rows.Next() {
		var o open
		if rows.Scan(&o.id, &o.ref, &o.acct, &o.seen) == nil {
			os_ = append(os_, o)
		}
	}
	rows.Close()
	for _, o := range os_ {
		total, err := s.provider.CollectionReceived(ctx, o.ref, o.acct)
		if err != nil || total <= o.seen {
			continue // unknown, or nothing new
		}
		if err := s.statusCheck(ctx, o.id, total); err != nil {
			slog.Error("reconcile: apply status check", "payment", o.id, "err", err)
		}
	}
}

// ---------- refunds and payouts ----------
// Both run inside the caller's transaction, next to the booking change.

// Refund owes the booking amount back to the passenger (any overpayment
// was already refunded when it arrived). No-op if the booking was never paid;
// a partly paid one is refunded when its payment closes.
func (s *Service) Refund(ctx context.Context, tx pgx.Tx, bookingID, passengerID string) error {
	var amount int64
	err := tx.QueryRow(ctx, `SELECT amount_kobo FROM payments WHERE booking_id = $1 AND status = 'paid'`, bookingID).Scan(&amount)
	if db.IsNoRows(err) {
		return nil
	}
	if err != nil {
		return err
	}
	return s.owe(ctx, tx, "refund", passengerID, &bookingID, nil, amount, "refund:booking:"+bookingID)
}

// RefundIfCancelled is SQL for what the passenger of a booking b gets back if we
// cancel it: the fare if it is paid, or what has arrived of it so far.
const RefundIfCancelled = `COALESCE((SELECT CASE rp.status WHEN 'paid' THEN rp.amount_kobo WHEN 'awaiting' THEN rp.received_kobo ELSE 0 END
	FROM payments rp WHERE rp.booking_id = b.id), 0)::bigint`

// RefundPart owes part of a paid booking's fare back to the passenger
// (a no-show's refund, or the no-show fee returned after a dispute). why
// names the occasion and keeps the transfer's reference unique per booking.
func (s *Service) RefundPart(ctx context.Context, tx pgx.Tx, bookingID, passengerID, why string, amountKobo int64) error {
	if amountKobo <= 0 {
		return nil
	}
	var paid bool
	if err := tx.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM payments WHERE booking_id = $1 AND status = 'paid')`, bookingID).Scan(&paid); err != nil {
		return err
	}
	if !paid {
		return nil
	}
	return s.owe(ctx, tx, "refund", passengerID, &bookingID, nil, amountKobo, "refund:"+why+":"+bookingID)
}

// Earning is money a booking brought in that the driver gets a share of, with
// the commission of the rules that booking was made under.
type Earning struct {
	AmountKobo    int64
	CommissionPct int64
}

// Payout owes the driver their share of every given earning, as one transfer.
func (s *Service) Payout(ctx context.Context, tx pgx.Tx, tripID, driverID string, earnings []Earning) error {
	var total int64
	for _, e := range earnings {
		share, _ := pricing.Rates{CommissionPct: e.CommissionPct}.Split(e.AmountKobo)
		total += share
	}
	if total == 0 {
		return nil
	}
	return s.owe(ctx, tx, "payout", driverID, nil, &tripID, total, "payout:trip:"+tripID)
}

func (s *Service) owe(ctx context.Context, tx pgx.Tx, kind, userID string, bookingID, tripID *string, amount int64, ref string) error {
	_, err := tx.Exec(ctx, `INSERT INTO transfers (kind, user_id, booking_id, trip_id, amount_kobo, reference, status)
		VALUES ($1, $2, $3, $4, $5, $6, 'ready')
		ON CONFLICT (reference) DO NOTHING`, kind, userID, bookingID, tripID, amount, ref)
	return err
}

// Withdraw asks for everything a person is owed to go to their saved bank
// account and returns how much that is. An admin approves it first, or the
// server does when that is switched on (auto.go). Each transfer leaves "ready"
// in one statement, so two taps, or two phones, can't send the same money twice.
func (s *Service) Withdraw(ctx context.Context, userID string) (int64, error) {
	account, err := s.BankAccount(ctx, userID)
	if err != nil {
		return 0, err
	}
	if account == nil {
		return 0, &httpx.Error{Status: http.StatusConflict, Code: "bank_account_required", Message: "add your bank account first"}
	}
	var total int64
	left := 0
	err = db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var ids []int64
		if err := tx.QueryRow(ctx, `WITH going AS (
				UPDATE transfers SET status = 'requested', requested_at = now(), review_note = NULL, alerted_at = NULL
				WHERE user_id = $1 AND status = 'ready' RETURNING id, amount_kobo)
			SELECT COALESCE(SUM(amount_kobo), 0)::bigint, COALESCE(array_agg(id), '{}') FROM going`, userID).Scan(&total, &ids); err != nil || total == 0 {
			return err
		}
		var err error
		left, err = s.autoApprove(ctx, tx, userID, ids)
		return err
	})
	if err != nil {
		return 0, err
	}
	if total == 0 {
		return 0, &httpx.Error{Status: http.StatusConflict, Code: "nothing_to_withdraw", Message: "there is nothing to withdraw right now"}
	}
	if left > 0 {
		s.waiting()
	}
	return total, nil
}

// ---------- the sender ----------

// A failed transfer waits longer before each new try, so a bank outage of a
// few hours clears on its own. After MaxAttempts tries (about a day) it
// waits for an admin to retry it.
var retryAfter = []time.Duration{
	time.Minute, 5 * time.Minute, 15 * time.Minute, time.Hour, 3 * time.Hour, 6 * time.Hour, 12 * time.Hour,
}

// MaxAttempts is how many times a transfer is tried before it needs an admin.
const MaxAttempts = 8

// nextTry is when a transfer that has now failed `failures` times may be tried again.
func nextTry(now time.Time, failures int) time.Time {
	i := failures - 1
	if i < 0 {
		i = 0
	}
	if i >= len(retryAfter) {
		i = len(retryAfter) - 1
	}
	return now.Add(retryAfter[i])
}

func (s *Service) RunWorker(ctx context.Context) {
	t := time.NewTicker(30 * time.Second)
	defer t.Stop()
	for {
		if err := s.closeEnded(ctx); err != nil {
			slog.Error("close payments", "err", err)
		}
		s.reconcile(ctx)
		s.SendQueued(ctx)
		s.checkPending(ctx)
		select {
		case <-ctx.Done():
			return
		case <-t.C:
		}
	}
}

// How long the bank gets before we ask how a transfer ended, and how long "never
// heard of it" can still mean "not yet".
const (
	askAfter      = 45 * time.Second
	notFoundAfter = time.Hour
)

// bankRef is the reference a transfer goes to the bank under. It stays the same
// through crashes, timeouts and unclear answers, so the bank can spot a repeat.
// Only a final refusal earns a new one.
func bankRef(ref string, refusals int) string {
	if refusals == 0 {
		return ref
	}
	return fmt.Sprintf("%s:again:%d", ref, refusals)
}

// SendQueued sends what's due. Each transfer is claimed with SKIP LOCKED
// and sent with our unique reference, so a crash mid-send can't pay twice.
func (s *Service) SendQueued(ctx context.Context) {
	for range 20 {
		sent, err := s.sendOne(ctx)
		if err != nil {
			slog.Error("transfer sweep", "err", err)
			return
		}
		if !sent {
			return
		}
	}
}

func (s *Service) sendOne(ctx context.Context) (bool, error) {
	found := false
	var sentTo string
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var id int64
		var kind, userID, ref string
		var amount int64
		var attempts, refusals int
		err := tx.QueryRow(ctx, `SELECT id, kind, user_id, reference, amount_kobo, attempts, refusals FROM transfers
			WHERE status IN ('queued', 'failed') AND approved_at IS NOT NULL AND attempts < $1 AND next_attempt_at <= now()
			ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED`, MaxAttempts).Scan(&id, &kind, &userID, &ref, &amount, &attempts, &refusals)
		if db.IsNoRows(err) {
			return nil
		}
		if err != nil {
			return err
		}
		found = true
		failed := func(reason string, refused bool) error {
			slog.Warn("transfer failed", "ref", ref, "err", reason)
			_, err := tx.Exec(ctx, `UPDATE transfers SET status = 'failed', attempts = attempts + 1, refusals = refusals + $4::bool::int, last_error = $2, next_attempt_at = $3 WHERE id = $1`,
				id, reason, nextTry(time.Now(), attempts+1), refused)
			return err
		}
		var bankCode, name string
		var acct *string
		err = tx.QueryRow(ctx, `SELECT bank_code, account_name, account_number FROM bank_accounts WHERE user_id = $1`, userID).
			Scan(&bankCode, &name, &acct)
		if db.IsNoRows(err) {
			_, err = tx.Exec(ctx, `UPDATE transfers SET status = 'ready', approved_at = NULL, approved_by = NULL WHERE id = $1`, id)
			return err
		}
		if err != nil {
			return err
		}
		if acct == nil {
			// Recorded as a failure so one unreadable account can't hold up the queue.
			return failed("saved bank account can't be read; they need to add it again", false)
		}
		narration := map[string]string{"refund": "Transporter refund", "payout": "Transporter trip payout"}[kind]
		pref, sendErr := s.provider.Transfer(ctx, payment.TransferRequest{
			Reference: bankRef(ref, refusals), BankCode: bankCode, AccountNumber: *acct, AccountName: name, AmountKobo: amount, Narration: narration,
		})
		switch {
		case errors.Is(sendErr, payment.ErrTransferPending):
			_, err = tx.Exec(ctx, `UPDATE transfers SET status = 'pending', attempts = attempts + 1, provider_ref = NULLIF($2, ''),
				pending_at = now(), next_attempt_at = $3 WHERE id = $1`, id, pref, time.Now().Add(askAfter))
		case sendErr != nil:
			err = failed(sendErr.Error(), errors.Is(sendErr, payment.ErrTransferRefused))
		default:
			_, err = tx.Exec(ctx, `UPDATE transfers SET status = 'sent', attempts = attempts + 1, provider_ref = $2, sent_at = now(), last_error = NULL WHERE id = $1`, id, pref)
			sentTo = userID
		}
		return err
	})
	if err == nil && sentTo != "" {
		s.tell(sentTo, "withdrawal.sent")
	}
	return found, err
}

// checkPending asks the bank how pending transfers ended.
func (s *Service) checkPending(ctx context.Context) {
	rows, err := s.pool.Query(ctx, `SELECT id, user_id, reference, attempts, refusals, COALESCE(pending_at, created_at) FROM transfers
		WHERE status = 'pending' AND next_attempt_at <= now() ORDER BY next_attempt_at LIMIT 20`)
	if err != nil {
		slog.Error("pending transfers", "err", err)
		return
	}
	type p struct {
		id       int64
		user     string
		ref      string
		attempts int
		refusals int
		since    time.Time
	}
	var ps []p
	for rows.Next() {
		var x p
		if rows.Scan(&x.id, &x.user, &x.ref, &x.attempts, &x.refusals, &x.since) == nil {
			ps = append(ps, x)
		}
	}
	rows.Close()
	for _, x := range ps {
		waited := time.Since(x.since)
		state, err := s.provider.TransferStatus(ctx, bankRef(x.ref, x.refusals))
		if err != nil {
			slog.Warn("transfer status", "ref", x.ref, "err", err)
			state = payment.TransferPending
		}
		if state == payment.TransferNotFound && waited < notFoundAfter {
			state = payment.TransferPending // it may not have got there yet
		}
		switch state {
		case payment.TransferPending:
			// Ask again, less often as it drags on, and let others have a turn.
			_, _ = s.pool.Exec(ctx, `UPDATE transfers SET next_attempt_at = $2 WHERE id = $1 AND status = 'pending'`,
				x.id, time.Now().Add(min(max(waited/4, askAfter), 15*time.Minute)))
		case payment.TransferNotFound:
			// The bank never took it: send it again under the same reference, so if it did after all, it is a repeat.
			_, _ = s.pool.Exec(ctx, `UPDATE transfers SET status = 'failed', last_error = 'the bank never received it', next_attempt_at = $2
				WHERE id = $1 AND status = 'pending'`, x.id, nextTry(time.Now(), x.attempts))
		case payment.TransferSent:
			if tag, err := s.pool.Exec(ctx, `UPDATE transfers SET status = 'sent', sent_at = now(), last_error = NULL WHERE id = $1 AND status = 'pending'`, x.id); err == nil && tag.RowsAffected() == 1 {
				s.tell(x.user, "withdrawal.sent")
			}
		case payment.TransferFailed:
			// Confirmed not sent: safe to try again, under a new reference.
			_, _ = s.pool.Exec(ctx, `UPDATE transfers SET status = 'failed', refusals = refusals + 1, last_error = 'bank reported the transfer failed', next_attempt_at = $2
				WHERE id = $1 AND status = 'pending'`, x.id, nextTry(time.Now(), x.attempts))
		}
	}
}

// Retry lets an admin send a transfer again after it ran out of attempts.
func (s *Service) Retry(ctx context.Context, adminID string, id int64) error {
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var userID, kind string
		var amount int64
		err := tx.QueryRow(ctx, `UPDATE transfers SET status = 'queued', attempts = 0, next_attempt_at = now()
			WHERE id = $1 AND status = 'failed' AND approved_at IS NOT NULL RETURNING user_id::text, kind, amount_kobo`, id).Scan(&userID, &kind, &amount)
		if db.IsNoRows(err) {
			return httpx.Conflict("only failed transfers can be retried")
		}
		if err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.WithdrawalRetried, PersonID: userID, AmountKobo: amount, Detail: kind})
	})
	if err != nil {
		return err
	}
	go s.SendQueued(context.WithoutCancel(context.Background()))
	return nil
}

// ---------- what a person sees ----------

type Transfer struct {
	ID         int64      `json:"id"`
	Kind       string     `json:"kind"`
	BookingID  *string    `json:"booking_id"`
	TripID     *string    `json:"trip_id"`
	AmountKobo int64      `json:"amount_kobo"`
	Status     string     `json:"status"`
	CreatedAt  time.Time  `json:"created_at"`
	SentAt     *time.Time `json:"sent_at"`
	Note       *string    `json:"note"` // why a withdrawal was sent back, while it can be asked for again
}

func (s *Service) MyTransfers(ctx context.Context, userID string) ([]Transfer, error) {
	rows, err := s.pool.Query(ctx, `SELECT id, kind, booking_id, trip_id, amount_kobo,
			CASE WHEN status IN ('failed', 'pending') THEN 'queued' ELSE status END, created_at, sent_at,
			CASE WHEN status = 'ready' THEN review_note END
		FROM transfers WHERE user_id = $1 ORDER BY created_at DESC LIMIT 50`, userID)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Transfer, error) {
		var t Transfer
		err := row.Scan(&t.ID, &t.Kind, &t.BookingID, &t.TripID, &t.AmountKobo, &t.Status, &t.CreatedAt, &t.SentAt, &t.Note)
		return t, err
	})
}
