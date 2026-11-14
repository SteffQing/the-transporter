package payment

import (
	"context"
	"net/http"
)

// Kuda will implement Provider with the Kuda Business API.
//
// Status: stub. Fill it in once a Kuda Business account (needs CAC) has API
// access. Relevant docs:
//   - Auth: https://business-support.kuda.com/en/articles/15363774-how-to-authenticate-kuda-business-api-requests
//   - Dynamic virtual accounts: https://business-support.kuda.com/en/articles/15363777-getting-paid-with-dynamic-virtual-accounts
//   - Webhooks: https://business-support.kuda.com/en/articles/17245267-handling-kuda-business-api-webhooks
//   - Bulk payouts (driver earnings): https://business-support.kuda.com/en/articles/15363776-bulk-payments-with-the-kuda-business-api
//
// Test (UAT) and live use the same request shape with different keys/base URL.
type Kuda struct {
	BaseURL string
	Email   string
	APIKey  string
	Client  *http.Client
}

func (k *Kuda) Name() string { return "kuda" }

func (k *Kuda) CreateVirtualAccount(ctx context.Context, userID, fullName, email string) (VirtualAccount, error) {
	if k.APIKey == "" {
		return VirtualAccount{}, ErrNotConfigured
	}
	// TODO: get an access token (cache it until expiry), then call the
	// create-virtual-account service with userID as our reference.
	return VirtualAccount{}, ErrNotConfigured
}

func (k *Kuda) ParseWebhook(r *http.Request) ([]Deposit, error) {
	// TODO: verify the webhook the way Kuda's docs require, then map the
	// payload to Deposits. Always re-check the transaction status with Kuda's
	// API before crediting, rather than trusting the webhook body alone.
	return nil, ErrNotConfigured
}
