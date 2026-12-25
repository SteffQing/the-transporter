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

// CollectionAccount is a one-off account number for one booking. Transfers
// into it add up towards Amount (several partial transfers are fine); we
// close it when the booking is paid or its payment window ends.
type CollectionAccount struct {
	Provider      string    `json:"provider"`
	AccountNumber string    `json:"account_number"`
	AccountName   string    `json:"account_name"`
	BankName      string    `json:"bank_name"`
	AmountKobo    int64     `json:"amount_kobo"`
	ReceivedKobo  int64     `json:"received_kobo"` // so far; partial transfers add up
	ExpiresAt     time.Time `json:"expires_at"`
	ProviderRef   string    `json:"-"`
}

// Deposit is a confirmed inbound transfer reported by the provider's webhook.
type Deposit struct {
	TxnID         string // provider's unique transaction id; used for idempotency
	AccountNumber string // which collection account received it
	AmountKobo    int64  // what the payer sent (before any bank fee)
	ClientRef     string // our creation reference, when the bank echoes it back
}

// Webhook is what one notification from the bank says.
type Webhook struct {
	Deposits []Deposit
	Reversed []string // provider references of our transfers that came back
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
	// returns the deposits and reversals it reports.
	ParseWebhook(r *http.Request) (Webhook, error)
	Banks(ctx context.Context) ([]Bank, error)
	// ResolveAccount is the bank's name enquiry: whose account is this?
	ResolveAccount(ctx context.Context, bankCode, accountNumber string) (string, error)
	// CollectionReceived asks the bank how much a collection account has
	// received in total, or -1 if it can't tell. Used to catch payments
	// whose webhook never arrived.
	CollectionReceived(ctx context.Context, providerRef, accountNumber string) (int64, error)
	// Transfer sends money out. It returns ErrTransferPending when the bank
	// may have accepted it but the outcome isn't final; ask TransferStatus later
	// and never resend with a new reference. ErrTransferRefused is a final no:
	// nothing moved, and another try needs a new reference. Any other error
	// means it was never sent.
	Transfer(ctx context.Context, t TransferRequest) (providerRef string, err error)
	TransferStatus(ctx context.Context, reference string) (TransferState, error)
}

type TransferState int

const (
	TransferPending TransferState = iota
	TransferSent
	TransferFailed
	TransferNotFound // the bank has no record of it, which soon after sending can just mean "not yet"
)

var (
	ErrNotConfigured   = errors.New("payment provider is not configured")
	ErrAccountNotFound = errors.New("account not found at that bank")
	ErrTransferPending = errors.New("transfer accepted, outcome not final yet")
	ErrTransferRefused = errors.New("the bank refused the transfer")
	ErrBadWebhook      = errors.New("webhook failed authentication")
)
