package payment

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"
)

// PaystackNames answers "whose account is this?" for real while another
// provider (the mock) moves the money. Paystack's lookup is free. Kuda has its
// own bank codes and name enquiry, so this never wraps Kuda.
type PaystackNames struct {
	Provider
	SecretKey string
	BaseURL   string // default https://api.paystack.co

	mu     sync.Mutex
	banks  []Bank
	loaded time.Time
}

const banksFor = 24 * time.Hour

var paystackClient = &http.Client{Timeout: 10 * time.Second}

func (p *PaystackNames) Banks(ctx context.Context) ([]Bank, error) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if len(p.banks) > 0 && time.Since(p.loaded) < banksFor {
		return p.banks, nil
	}
	var data []struct {
		Name   string `json:"name"`
		Code   string `json:"code"`
		Active bool   `json:"active"`
	}
	if err := p.get(ctx, "/bank?country=nigeria", &data); err != nil {
		return nil, err
	}
	seen := map[string]bool{}
	var out []Bank
	for _, b := range data {
		if b.Active && b.Code != "" && !seen[b.Code] {
			seen[b.Code] = true
			out = append(out, Bank{Code: b.Code, Name: b.Name})
		}
	}
	if len(out) == 0 {
		return nil, errors.New("paystack: no banks listed")
	}
	p.banks, p.loaded = out, time.Now()
	return out, nil
}

func (p *PaystackNames) ResolveAccount(ctx context.Context, bankCode, acct string) (string, error) {
	var data struct {
		AccountName string `json:"account_name"`
	}
	err := p.get(ctx, "/bank/resolve?"+url.Values{"account_number": {acct}, "bank_code": {bankCode}}.Encode(), &data)
	if err == nil && data.AccountName == "" {
		err = ErrAccountNotFound
	}
	return data.AccountName, err
}

func (p *PaystackNames) get(ctx context.Context, path string, into any) error {
	base := p.BaseURL
	if base == "" {
		base = "https://api.paystack.co"
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, base+path, nil)
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+p.SecretKey)
	res, err := paystackClient.Do(req)
	if err != nil {
		return fmt.Errorf("paystack: %w", err)
	}
	defer res.Body.Close()
	var out struct {
		Status  bool            `json:"status"`
		Message string          `json:"message"`
		Data    json.RawMessage `json:"data"`
	}
	if err := json.NewDecoder(io.LimitReader(res.Body, 2<<20)).Decode(&out); err != nil {
		return fmt.Errorf("paystack: HTTP %d: %w", res.StatusCode, err)
	}
	if res.StatusCode != http.StatusOK || !out.Status {
		// Everything else (bad key, daily limit) is our problem, not a wrong number.
		if strings.Contains(strings.ToLower(out.Message), "could not resolve account") {
			return ErrAccountNotFound
		}
		return fmt.Errorf("paystack: HTTP %d: %s", res.StatusCode, out.Message)
	}
	return json.Unmarshal(out.Data, into)
}
