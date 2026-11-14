package payment

import (
	"context"
	"net/http"
	"time"
)

// Kuda will implement Provider with the Kuda Business API.
//
// Status: stub until the Kuda Business account (needs CAC) has API access.
// Docs:
//   - Auth: https://business-support.kuda.com/en/articles/15363774-how-to-authenticate-kuda-business-api-requests
//   - Collections: https://business-support.kuda.com/en/articles/15363777-getting-paid-with-dynamic-virtual-accounts
//     Use isFlexiblePayment=false with the exact amount, one account per booking.
//   - Webhooks: https://business-support.kuda.com/en/articles/17245267-handling-kuda-business-api-webhooks
//   - Name enquiry + single transfer for refunds and payouts (N15 per transfer).
//
// To confirm with Kuda before going live:
//   - can a dynamic account expire, or must we close it ourselves at pay_by?
//   - the collection fee (0.3% capped at N80, or 1% capped at N500?)
type Kuda struct {
	BaseURL string
	Email   string
	APIKey  string
	Client  *http.Client
}

func (k *Kuda) Name() string { return "kuda" }

func (k *Kuda) CreateCollection(ctx context.Context, ref, label string, amount int64, exp time.Time) (CollectionAccount, error) {
	return CollectionAccount{}, ErrNotConfigured
}

func (k *Kuda) ParseWebhook(r *http.Request) ([]Deposit, error) {
	// Verify the webhook the way Kuda's docs require, then re-check the
	// transaction status with Kuda's API before trusting the body.
	return nil, ErrNotConfigured
}

func (k *Kuda) Banks(ctx context.Context) ([]Bank, error) { return nil, ErrNotConfigured }

func (k *Kuda) ResolveAccount(ctx context.Context, bankCode, acct string) (string, error) {
	return "", ErrNotConfigured
}

func (k *Kuda) Transfer(ctx context.Context, t TransferRequest) (string, error) {
	return "", ErrNotConfigured
}
