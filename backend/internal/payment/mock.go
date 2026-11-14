package payment

import (
	"context"
	"encoding/json"
	"fmt"
	"hash/fnv"
	"net/http"
)

// Mock is for development until the Kuda account is live. Its webhook accepts
// {"reference":"...","account_number":"...","amount_kobo":50000} with no
// signature, so never enable it in production.
type Mock struct{}

func (Mock) Name() string { return "mock" }

func (Mock) CreateVirtualAccount(_ context.Context, userID, fullName, _ string) (VirtualAccount, error) {
	h := fnv.New32a()
	h.Write([]byte(userID))
	return VirtualAccount{
		Provider:      "mock",
		AccountNumber: fmt.Sprintf("99%08d", h.Sum32()%100_000_000),
		AccountName:   "Transporter/" + fullName,
		BankName:      "Mock Bank",
		ProviderRef:   "mock-" + userID,
	}, nil
}

func (Mock) ParseWebhook(r *http.Request) ([]Deposit, error) {
	var in struct {
		Reference     string `json:"reference"`
		AccountNumber string `json:"account_number"`
		AmountKobo    int64  `json:"amount_kobo"`
	}
	if err := json.NewDecoder(r.Body).Decode(&in); err != nil {
		return nil, err
	}
	if in.Reference == "" || in.AccountNumber == "" || in.AmountKobo <= 0 {
		return nil, fmt.Errorf("reference, account_number and positive amount_kobo are required")
	}
	return []Deposit{{Reference: in.Reference, AccountNumber: in.AccountNumber, AmountKobo: in.AmountKobo}}, nil
}
