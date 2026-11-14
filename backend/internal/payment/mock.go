package payment

import (
	"context"
	"encoding/json"
	"fmt"
	"hash/fnv"
	"net/http"
	"strings"
	"sync"
	"time"
)

// Mock is for development until the Kuda account is live. Its webhook accepts
// {"txn_id":"...","account_number":"...","amount_kobo":50000} with no
// signature, so it's refused in production (see main.go).
//
// Name enquiry: Lookup gets first say (main.go resolves a user's phone
// number without the leading 0 to their own name, the way OPay and
// Moniepoint accounts work); anything else is "TEST ACCOUNT HOLDER".
// Transfers always succeed, except to an account starting with "000".
type Mock struct {
	Lookup func(ctx context.Context, acct string) (string, bool)
	mu     sync.Mutex
	Sent   []TransferRequest
}

func (*Mock) Name() string { return "mock" }

func (*Mock) CreateCollection(_ context.Context, ref, label string, amount int64, exp time.Time) (CollectionAccount, error) {
	h := fnv.New32a()
	h.Write([]byte(ref))
	return CollectionAccount{
		Provider:      "mock",
		AccountNumber: fmt.Sprintf("99%08d", h.Sum32()%100_000_000),
		AccountName:   "Transporter/" + label,
		BankName:      "Mock Bank",
		AmountKobo:    amount,
		ExpiresAt:     exp,
		ProviderRef:   "mock-" + ref,
	}, nil
}

func (*Mock) ParseWebhook(r *http.Request) ([]Deposit, error) {
	var in struct {
		TxnID         string `json:"txn_id"`
		AccountNumber string `json:"account_number"`
		AmountKobo    int64  `json:"amount_kobo"`
	}
	if err := json.NewDecoder(r.Body).Decode(&in); err != nil {
		return nil, err
	}
	if in.TxnID == "" || in.AccountNumber == "" || in.AmountKobo <= 0 {
		return nil, fmt.Errorf("txn_id, account_number and positive amount_kobo are required")
	}
	return []Deposit{{TxnID: in.TxnID, AccountNumber: in.AccountNumber, AmountKobo: in.AmountKobo}}, nil
}

func (*Mock) Banks(context.Context) ([]Bank, error) {
	return []Bank{
		{"999", "Mock Bank"}, {"50211", "Kuda"}, {"044", "Access Bank"}, {"058", "GTBank"},
		{"999992", "OPay"}, {"999991", "PalmPay"}, {"50515", "Moniepoint"}, {"033", "UBA"}, {"057", "Zenith Bank"},
	}, nil
}

func (m *Mock) ResolveAccount(ctx context.Context, _, acct string) (string, error) {
	if len(acct) != 10 {
		return "", ErrAccountNotFound
	}
	if m.Lookup != nil {
		if n, ok := m.Lookup(ctx, acct); ok {
			return strings.ToUpper(n), nil
		}
	}
	return "TEST ACCOUNT HOLDER", nil
}

func (m *Mock) Transfer(_ context.Context, t TransferRequest) (string, error) {
	if strings.HasPrefix(t.AccountNumber, "000") {
		return "", fmt.Errorf("mock: transfer to %s declined", t.AccountNumber)
	}
	m.mu.Lock()
	defer m.mu.Unlock()
	for _, s := range m.Sent {
		if s.Reference == t.Reference {
			return "mock-" + t.Reference, nil // idempotent, like a real bank should be
		}
	}
	m.Sent = append(m.Sent, t)
	return "mock-" + t.Reference, nil
}
