// Package wallet holds rider and driver balances. Riders top up by bank
// transfer into their own virtual account; rides are deducted automatically
// when they complete. Every change is an append-only ledger entry.
package wallet

import (
	"context"
	"fmt"
	"log/slog"
	"net/http"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

type Service struct {
	store    *store
	provider payment.Provider
	rates    pricing.Rates
}

func NewService(pool *pgxpool.Pool, provider payment.Provider, rates pricing.Rates) *Service {
	return &Service{store: &store{pool}, provider: provider, rates: rates}
}

func (s *Service) Balance(ctx context.Context, userID string) (int64, error) {
	return s.store.balance(ctx, s.store.pool, userID)
}

func (s *Service) Entries(ctx context.Context, userID string) ([]Entry, error) {
	return s.store.entries(ctx, userID, 50)
}

// VirtualAccount returns the user's top-up account, creating it on first use.
func (s *Service) VirtualAccount(ctx context.Context, userID string) (payment.VirtualAccount, error) {
	va, ok, err := s.store.virtualAccount(ctx, userID)
	if err != nil || ok {
		return va, err
	}
	name, email, err := s.store.userNameEmail(ctx, userID)
	if err != nil {
		return va, err
	}
	if name == "" {
		return va, httpx.BadRequest("set your full name first; it appears on the account")
	}
	va, err = s.provider.CreateVirtualAccount(ctx, userID, name, email)
	if err != nil {
		return va, err
	}
	if err := s.store.saveVirtualAccount(ctx, userID, va); err != nil {
		return va, err
	}
	return va, nil
}

// HandleWebhook credits wallets for deposits the provider reports. Safe to
// receive the same webhook twice: references are unique in the ledger.
func (s *Service) HandleWebhook(r *http.Request) error {
	deposits, err := s.provider.ParseWebhook(r)
	if err != nil {
		return httpx.BadRequest("invalid webhook: " + err.Error())
	}
	ctx := r.Context()
	for _, d := range deposits {
		userID, err := s.store.userByAccount(ctx, d.AccountNumber)
		if db.IsNoRows(err) {
			slog.Warn("deposit to unknown account", "account", d.AccountNumber, "ref", d.Reference)
			continue
		}
		if err != nil {
			return err
		}
		ref := s.provider.Name() + ":" + d.Reference
		if _, _, err := s.store.post(ctx, s.store.pool, userID, "topup", d.AmountKobo, ref, nil); err != nil {
			return err
		}
	}
	return nil
}

// ErrInsufficientFunds is returned when a ride can't be paid from the wallet.
var ErrInsufficientFunds = httpx.Conflict("wallet balance is too low; top up or pay cash")

// SettleTrip moves a completed wallet trip's fare: the rider is debited, the
// driver credited with their share. Run it in the same transaction that marks
// the trip completed (q is that transaction).
func (s *Service) SettleTrip(ctx context.Context, q db.DBTX, tripID, riderID, driverID string, fare int64) error {
	driverShare, _ := s.rates.Split(fare)
	bal, err := s.store.balance(ctx, q, riderID)
	if err != nil {
		return err
	}
	if bal < fare {
		return ErrInsufficientFunds
	}
	applied, ok, err := s.store.post(ctx, q, riderID, "ride_charge", -fare, "trip:"+tripID+":charge", &tripID)
	if err != nil {
		return err
	}
	if !applied {
		return nil // already settled
	}
	if !ok {
		return ErrInsufficientFunds
	}
	if _, _, err := s.store.post(ctx, q, driverID, "driver_earning", driverShare, "trip:"+tripID+":earning", &tripID); err != nil {
		return fmt.Errorf("credit driver: %w", err)
	}
	return nil
}
