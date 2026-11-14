// Package payment talks to the bank. Everything else depends only on the
// Provider interface, so moving from Kuda to another bank means one new file.
//
// We never hold balances. Money touches our account only between a passenger
// paying for a booking and it going out again as a driver payout or a refund.
package payment

import (
	"context"
	"errors"
	"net/http"
	"time"
)

// CollectionAccount is a one-off account number for one booking. It accepts
// exactly Amount, once, until it expires.
type CollectionAccount struct {
	Provider      string    `json:"provider"`
	AccountNumber string    `json:"account_number"`
	AccountName   string    `json:"account_name"`
	BankName      string    `json:"bank_name"`
	AmountKobo    int64     `json:"amount_kobo"`
	ExpiresAt     time.Time `json:"expires_at"`
	ProviderRef   string    `json:"-"`
}

// Deposit is a confirmed inbound transfer reported by the provider's webhook.
type Deposit struct {
	TxnID         string // provider's unique transaction id; used for idempotency
	AccountNumber string // which collection account received it
	AmountKobo    int64
}

type Bank struct {
	Code string `json:"code"`
	Name string `json:"name"`
}

type TransferRequest struct {
	Reference     string // ours, unique; the provider must reject a reused one
	BankCode      string
	AccountNumber string
	AccountName   string
	AmountKobo    int64
	Narration     string
}

type Provider interface {
	Name() string
	CreateCollection(ctx context.Context, reference, label string, amountKobo int64, expiresAt time.Time) (CollectionAccount, error)
	// ParseWebhook verifies the request really came from the provider and
	// returns the deposits it reports.
	ParseWebhook(r *http.Request) ([]Deposit, error)
	Banks(ctx context.Context) ([]Bank, error)
	// ResolveAccount is the bank's name enquiry: whose account is this?
	ResolveAccount(ctx context.Context, bankCode, accountNumber string) (string, error)
	// Transfer sends money out. Safe to retry with the same Reference.
	Transfer(ctx context.Context, t TransferRequest) (providerRef string, err error)
}

var (
	ErrNotConfigured   = errors.New("payment provider is not configured")
	ErrAccountNotFound = errors.New("account not found at that bank")
)
