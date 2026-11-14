// Package payment talks to the bank/payment provider. Everything else in the
// app depends only on the Provider interface, so swapping Kuda for Monnify,
// OPay or Paystack later means writing one new file.
package payment

import (
	"context"
	"errors"
	"net/http"
)

// VirtualAccount is a dedicated account number a rider transfers into to top
// up their wallet.
type VirtualAccount struct {
	Provider      string `json:"provider"`
	AccountNumber string `json:"account_number"`
	AccountName   string `json:"account_name"`
	BankName      string `json:"bank_name"`
	ProviderRef   string `json:"-"`
}

// Deposit is a confirmed inbound transfer reported by the provider's webhook.
type Deposit struct {
	Reference     string // provider's unique transaction id; used for idempotency
	AccountNumber string // which virtual account received it
	AmountKobo    int64
}

type Provider interface {
	Name() string
	CreateVirtualAccount(ctx context.Context, userID, fullName, email string) (VirtualAccount, error)
	// ParseWebhook verifies the request really came from the provider and
	// returns the deposits it reports.
	ParseWebhook(r *http.Request) ([]Deposit, error)
}

var ErrNotConfigured = errors.New("payment provider is not configured")
