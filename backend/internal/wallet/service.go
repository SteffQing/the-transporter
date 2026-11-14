// Package wallet holds balances. Passengers top up by bank transfer into their
// own virtual account and pay for bookings from the wallet; drivers are
// credited when a trip completes. Every change is an append-only ledger entry.
package wallet

import (
	"context"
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

// ErrInsufficientFunds is returned when the wallet can't cover a payment.
var ErrInsufficientFunds = httpx.Conflict("wallet balance is too low; top up by bank transfer and try again")

// Money for a booking moves in up to three steps, each idempotent by reference:
//   ChargeBooking  passenger -> held by us, when they pay
//   CreditDriver   held -> driver (minus commission), when the trip completes
//   RefundBooking  held -> passenger, when the booking is cancelled
// Run them inside the same transaction that changes the booking's status.

func (s *Service) ChargeBooking(ctx context.Context, q db.DBTX, bookingID, passengerID string, amount int64) error {
	bal, err := s.store.balance(ctx, q, passengerID)
	if err != nil {
		return err
	}
	if bal < amount {
		return ErrInsufficientFunds
	}
	applied, ok, err := s.store.post(ctx, q, passengerID, "ride_charge", -amount, "booking:"+bookingID+":charge", &bookingID)
	if err != nil {
		return err
	}
	if applied && !ok {
		return ErrInsufficientFunds
	}
	return nil
}

func (s *Service) RefundBooking(ctx context.Context, q db.DBTX, bookingID, passengerID string, amount int64) error {
	_, _, err := s.store.post(ctx, q, passengerID, "refund", amount, "booking:"+bookingID+":refund", &bookingID)
	return err
}

func (s *Service) CreditDriver(ctx context.Context, q db.DBTX, bookingID, driverID string, amount int64) error {
	share, _ := s.rates.Split(amount)
	_, _, err := s.store.post(ctx, q, driverID, "driver_earning", share, "booking:"+bookingID+":earning", &bookingID)
	return err
}
