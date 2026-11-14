package identity

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// Ninja is Ninja's Hosted KYC (ninja.ng): NIN lookup, selfie match and
// liveness on their mobile-first page, ₦300 per completed check.
//
// One-time setup in Ninja's dashboard (sandbox first):
//   - create a KYC flow with ID type NIN, selfie_required and
//     liveness_required on, and first_name/last_name as business-sourced
//     fields (we send the account's name so a different person's NIN fails)
//   - set the flow's webhook URL to https://api.yourdomain/v1/webhooks/identity
//   - set the flow's redirect URL to the app's deep link (transporter://verified)
//   - copy the flow id (vf_...), its signing secret and your secret key into
//     NINJA_FLOW_ID, NINJA_WEBHOOK_SECRET and NINJA_SECRET_KEY
//
// Sandbox: https://api.sandbox.ninja.boucloud.io, free, no business
// verification. Test NIN 77777777777, name James Bond, born 1975-01-01.
type Ninja struct {
	BaseURL       string
	SecretKey     string
	FlowID        string
	WebhookSecret string
	Client        *http.Client
}

func (n *Ninja) Name() string { return "ninja" }

func (n *Ninja) StartLink(ctx context.Context, ref, fullName string) (Link, error) {
	if n.SecretKey == "" || n.FlowID == "" {
		return Link{}, fmt.Errorf("ninja is not configured (NINJA_SECRET_KEY, NINJA_FLOW_ID)")
	}
	first, last := splitName(fullName)
	body, _ := json.Marshal(map[string]any{
		"customer_name": fullName,
		"customer_ref":  ref,
		"values":        map[string]string{"first_name": first, "last_name": last},
		"ttl_hours":     24,
	})
	url := strings.TrimRight(n.BaseURL, "/") + "/api/flows/" + n.FlowID + "/links"
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, url, bytes.NewReader(body))
	if err != nil {
		return Link{}, err
	}
	req.Header.Set("Authorization", "Bearer "+n.SecretKey)
	req.Header.Set("Content-Type", "application/json")
	c := n.Client
	if c == nil {
		c = &http.Client{Timeout: 15 * time.Second}
	}
	res, err := c.Do(req)
	if err != nil {
		return Link{}, fmt.Errorf("ninja: %w", err)
	}
	defer res.Body.Close()
	raw, _ := io.ReadAll(io.LimitReader(res.Body, 1<<20))
	if res.StatusCode >= 300 {
		return Link{}, fmt.Errorf("ninja: create link: HTTP %d: %s", res.StatusCode, strings.TrimSpace(string(raw)))
	}
	var out struct {
		ID        string    `json:"id"`
		URL       string    `json:"url"`
		ExpiresAt time.Time `json:"expires_at"`
	}
	if err := json.Unmarshal(raw, &out); err != nil || out.URL == "" {
		return Link{}, fmt.Errorf("ninja: create link: unexpected response")
	}
	return Link{ID: out.ID, URL: out.URL, ExpiresAt: out.ExpiresAt}, nil
}

func (n *Ninja) ParseWebhook(r *http.Request) (Result, bool, error) {
	raw, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		return Result{}, false, err
	}
	// HMAC-SHA256 of the raw body with the flow's signing secret, sent as
	// "hmac-sha256=<hex>". Checked before the body is parsed.
	sig := strings.TrimPrefix(r.Header.Get("X-Ninja-Signature"), "hmac-sha256=")
	want, _ := hex.DecodeString(sig)
	m := hmac.New(sha256.New, []byte(n.WebhookSecret))
	m.Write(raw)
	if n.WebhookSecret == "" || !hmac.Equal(want, m.Sum(nil)) {
		return Result{}, false, ErrBadSignature
	}
	var ev struct {
		Event   string `json:"event"`
		EventID string `json:"event_id"`
		Data    struct {
			VerificationID string   `json:"verification_id"`
			CustomerRef    string   `json:"customer_ref"`
			Outcome        string   `json:"outcome"`
			Score          *float64 `json:"score"`
			FaceScore      *float64 `json:"face_score"`
			Sandbox        bool     `json:"sandbox"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &ev); err != nil {
		return Result{}, false, err
	}
	if ev.Event != "verification.completed" {
		return Result{}, false, nil
	}
	d := ev.Data
	return Result{
		EventID: ev.EventID, Ref: d.CustomerRef, VerificationID: d.VerificationID,
		Outcome: d.Outcome, Score: d.Score, FaceScore: d.FaceScore, Sandbox: d.Sandbox,
	}, true, nil
}

// splitName: first word and last word ("Olatunde Stephen Olagbadun" ->
// Olatunde, Olagbadun). A single name goes in both.
func splitName(full string) (string, string) {
	w := strings.Fields(full)
	if len(w) == 0 {
		return "", ""
	}
	return w[0], w[len(w)-1]
}
