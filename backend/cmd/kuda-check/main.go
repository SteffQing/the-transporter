// Command kuda-check tries the Kuda keys in .env without moving any money:
// signing in, the bank list, our balance, and whose account
// KUDA_ACCOUNT_NUMBER is. Run it with `make kuda-check` or
// `go run ./cmd/kuda-check` from backend/, first with test keys and again after
// going live.
package main

import (
	"context"
	"fmt"
	"os"
	"strings"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/config"
	"github.com/steffqing/the-transporter/backend/internal/payment"
)

func main() {
	if err := check(); err != nil {
		fmt.Fprintln(os.Stderr, "FAILED:", err)
		os.Exit(1)
	}
}

func check() error {
	cfg, err := config.Load()
	if err != nil {
		return err
	}
	k := &payment.Kuda{BaseURL: cfg.KudaBaseURL, Email: cfg.KudaEmail, APIKey: cfg.KudaAPIKey, AccountNumber: cfg.KudaAccount}
	for name, v := range map[string]string{"KUDA_EMAIL": cfg.KudaEmail, "KUDA_API_KEY": cfg.KudaAPIKey, "KUDA_ACCOUNT_NUMBER": cfg.KudaAccount} {
		if v == "" {
			return fmt.Errorf("%s is not set", name)
		}
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()

	fmt.Println("Kuda at", cfg.KudaBaseURL)
	banks, err := k.Banks(ctx)
	if err != nil {
		return err
	}
	fmt.Printf("ok  signed in, %d banks\n", len(banks))
	kobo, err := k.Balance(ctx)
	if err != nil {
		return err
	}
	fmt.Printf("ok  balance NGN %d.%02d\n", kobo/100, kobo%100)
	for _, b := range banks {
		if strings.Contains(strings.ToLower(b.Name), "kuda") {
			name, err := k.ResolveAccount(ctx, b.Code, cfg.KudaAccount)
			if err != nil {
				return fmt.Errorf("KUDA_ACCOUNT_NUMBER at %s: %w", b.Name, err)
			}
			fmt.Printf("ok  KUDA_ACCOUNT_NUMBER belongs to %s\n", name)
			break
		}
	}
	if cfg.KudaHookUser == "" || cfg.KudaHookPass == "" {
		fmt.Println("--  KUDA_WEBHOOK_USERNAME and KUDA_WEBHOOK_PASSWORD are still missing; the API won't start with Kuda without them")
	}
	return nil
}
