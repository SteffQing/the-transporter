package wallet

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
)

type Entry struct {
	ID         int64     `json:"id"`
	BookingID  *string   `json:"booking_id"`
	Kind       string    `json:"kind"`
	AmountKobo int64     `json:"amount_kobo"`
	Reference  string    `json:"reference"`
	CreatedAt  time.Time `json:"created_at"`
}

type store struct{ pool *pgxpool.Pool }

func (s *store) balance(ctx context.Context, q db.DBTX, userID string) (int64, error) {
	var b int64
	err := q.QueryRow(ctx, `SELECT balance_kobo FROM wallets WHERE user_id = $1`, userID).Scan(&b)
	if db.IsNoRows(err) {
		return 0, nil
	}
	return b, err
}

func (s *store) entries(ctx context.Context, userID string, limit int) ([]Entry, error) {
	rows, err := s.pool.Query(ctx, `SELECT id, booking_id, kind, amount_kobo, reference, created_at
		FROM ledger_entries WHERE user_id = $1 ORDER BY created_at DESC LIMIT $2`, userID, limit)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Entry, error) {
		var e Entry
		err := row.Scan(&e.ID, &e.BookingID, &e.Kind, &e.AmountKobo, &e.Reference, &e.CreatedAt)
		return e, err
	})
}

// post writes one ledger entry and applies it to the balance. It returns
// applied=false if the reference was already posted (duplicate webhook), and
// ok=false if a debit would make the balance negative.
func (s *store) post(ctx context.Context, q db.DBTX, userID, kind string, amount int64, ref string, bookingID *string) (applied, ok bool, err error) {
	tag, err := q.Exec(ctx, `INSERT INTO ledger_entries (user_id, booking_id, kind, amount_kobo, reference)
		VALUES ($1, $2, $3, $4, $5) ON CONFLICT (reference) DO NOTHING`, userID, bookingID, kind, amount, ref)
	if err != nil {
		return false, false, err
	}
	if tag.RowsAffected() == 0 {
		return false, true, nil
	}
	if amount >= 0 {
		// Credit: create the wallet on first top-up.
		tag, err = q.Exec(ctx, `
			INSERT INTO wallets (user_id, balance_kobo) VALUES ($1, $2)
			ON CONFLICT (user_id) DO UPDATE
				SET balance_kobo = wallets.balance_kobo + EXCLUDED.balance_kobo, updated_at = now()`, userID, amount)
	} else {
		// Debit: only if the balance covers it.
		tag, err = q.Exec(ctx, `
			UPDATE wallets SET balance_kobo = balance_kobo + $2, updated_at = now()
			WHERE user_id = $1 AND balance_kobo + $2 >= 0`, userID, amount)
	}
	if err != nil {
		return false, false, err
	}
	return true, tag.RowsAffected() == 1, nil
}

func (s *store) virtualAccount(ctx context.Context, userID string) (payment.VirtualAccount, bool, error) {
	var va payment.VirtualAccount
	err := s.pool.QueryRow(ctx, `SELECT provider, account_number, account_name, bank_name, provider_ref
		FROM virtual_accounts WHERE user_id = $1`, userID).
		Scan(&va.Provider, &va.AccountNumber, &va.AccountName, &va.BankName, &va.ProviderRef)
	if db.IsNoRows(err) {
		return va, false, nil
	}
	return va, err == nil, err
}

func (s *store) saveVirtualAccount(ctx context.Context, userID string, va payment.VirtualAccount) error {
	_, err := s.pool.Exec(ctx, `INSERT INTO virtual_accounts
		(user_id, provider, account_number, account_name, bank_name, provider_ref)
		VALUES ($1, $2, $3, $4, $5, $6) ON CONFLICT (user_id) DO NOTHING`,
		userID, va.Provider, va.AccountNumber, va.AccountName, va.BankName, va.ProviderRef)
	return err
}

func (s *store) userByAccount(ctx context.Context, accountNumber string) (string, error) {
	var id string
	err := s.pool.QueryRow(ctx, `SELECT user_id FROM virtual_accounts WHERE account_number = $1`, accountNumber).Scan(&id)
	return id, err
}

func (s *store) userNameEmail(ctx context.Context, userID string) (name, email string, err error) {
	err = s.pool.QueryRow(ctx, `SELECT full_name, email FROM users WHERE id = $1`, userID).Scan(&name, &email)
	return
}
