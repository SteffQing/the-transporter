package payment

import (
	"bytes"
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/base32"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"math"
	"net/http"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"
	"unicode"
)

// Kuda implements Provider with the Kuda Business API (v2.1).
//
// FIRST SANDBOX RUN: set KUDA_DEBUG=1. It logs every raw Kuda response and
// webhook body (ignored when APP_ENV=prod), so field names below can be
// checked against what Kuda really sends.
//
// Setup: KUDA_BASE_URL (UAT https://kuda-openapi-uat.kudabank.com/v2.1, live
// https://kuda-openapi.kuda.com/v2.1), KUDA_EMAIL, KUDA_API_KEY,
// KUDA_ACCOUNT_NUMBER (the business account transfers are sent from), and the
// webhook username/password set in Kuda Business > API > Settings > Webhooks.
//
// How it works, from Kuda's Business API guides:
//   - POST {base}/Account/GetToken {email, apiKey} returns a raw JWT string.
//   - Every other call is POST {base} with {serviceType, requestRef, data}
//     and "Authorization: Bearer <token>". Amounts are kobo.
//   - Collections: ADMIN_CREATE_DYNAMIC_COLLECTION_ACCOUNT with
//     isFlexiblePayment=false: the passenger sends the full amount once;
//     DYNAMIC_COLLECTION_ACCOUNT_TSQ reports what has arrived.
//   - Webhooks carry "username" (plain) and "password" (base64) headers, no
//     signature. Kuda reuses expired account numbers, so money/ matches a
//     deposit to an open payment, not to an account number forever.
//   - Transfers: NAME_ENQUIRY then SINGLE_FUND_TRANSFER. Response codes:
//     00 done, 01/91/k91 pending (check with TRANSACTION_STATUS_QUERY, never
//     resend under a new reference), k25 not found (yet), k26 duplicate
//     reference, 51 no funds. A code we don't know counts as pending: asking
//     again costs nothing, sending twice does.
//   - References must be short and not look like a UUID, so ours are hashed
//     (shortRef).
//
// Checked against the guides on business-support.kuda.com on 25 December 2026.
// `make kuda-check` tries the keys without moving money.
//
// Kuda's guides don't publish every response body, so responses are read
// leniently: field names are matched case-insensitively wherever they sit
// under "data". Check the first sandbox run's logs (KUDA_DEBUG=1) against this.
type Kuda struct {
	BaseURL         string
	Email           string
	APIKey          string
	AccountNumber   string // our Kuda business account (source of transfers)
	WebhookUsername string
	WebhookPassword string
	Debug           bool
	Client          *http.Client

	mu        sync.Mutex
	token     string
	tokenAt   time.Time
	banks     []Bank
	banksAt   time.Time
	refSuffix func() string
}

func (k *Kuda) Name() string { return "kuda" }

func (k *Kuda) configured() error {
	if k.BaseURL == "" || k.Email == "" || k.APIKey == "" {
		return ErrNotConfigured
	}
	return nil
}

// ---------- transport ----------

// Kuda doesn't document token lifetime, so tokens are reused for 10 minutes
// and refreshed early on any 401.
const tokenReuse = 10 * time.Minute

func (k *Kuda) getToken(ctx context.Context, force bool) (string, error) {
	k.mu.Lock()
	defer k.mu.Unlock()
	if !force && k.token != "" && time.Since(k.tokenAt) < tokenReuse {
		return k.token, nil
	}
	body, _ := json.Marshal(map[string]string{"email": k.Email, "apiKey": k.APIKey})
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, strings.TrimRight(k.BaseURL, "/")+"/Account/GetToken", bytes.NewReader(body))
	if err != nil {
		return "", err
	}
	req.Header.Set("Content-Type", "application/json")
	res, err := k.client().Do(req)
	if err != nil {
		return "", fmt.Errorf("kuda token: %w", err)
	}
	defer res.Body.Close()
	raw, _ := io.ReadAll(io.LimitReader(res.Body, 64<<10))
	if res.StatusCode != http.StatusOK {
		return "", fmt.Errorf("kuda token: HTTP %d", res.StatusCode)
	}
	// Documented as a raw JWT string; tolerate a JSON-quoted string or {data: "..."} too.
	tok := strings.TrimSpace(string(raw))
	var s string
	if json.Unmarshal(raw, &s) == nil {
		tok = s
	} else if v := decodeAny(raw); v != nil {
		if t, ok := find(v, "token", "accessToken").(string); ok {
			tok = t
		}
	}
	if tok == "" || strings.HasPrefix(tok, "{") {
		return "", errors.New("kuda token: unexpected response")
	}
	k.token, k.tokenAt = tok, time.Now()
	return tok, nil
}

func (k *Kuda) client() *http.Client {
	if k.Client != nil {
		return k.Client
	}
	return &http.Client{Timeout: 20 * time.Second}
}

// call sends one service request and returns the decoded response body.
func (k *Kuda) call(ctx context.Context, service, ref string, data any) (map[string]any, error) {
	if err := k.configured(); err != nil {
		return nil, err
	}
	body, _ := json.Marshal(map[string]any{"serviceType": service, "requestRef": ref, "data": data})
	for attempt := 0; attempt < 2; attempt++ {
		tok, err := k.getToken(ctx, attempt > 0)
		if err != nil {
			return nil, err
		}
		req, err := http.NewRequestWithContext(ctx, http.MethodPost, strings.TrimRight(k.BaseURL, "/"), bytes.NewReader(body))
		if err != nil {
			return nil, err
		}
		req.Header.Set("Content-Type", "application/json")
		req.Header.Set("Authorization", "Bearer "+tok)
		res, err := k.client().Do(req)
		if err != nil {
			return nil, fmt.Errorf("kuda %s: %w", service, err)
		}
		raw, _ := io.ReadAll(io.LimitReader(res.Body, 2<<20))
		res.Body.Close()
		if res.StatusCode == http.StatusUnauthorized && attempt == 0 {
			continue // token expired: get a new one and retry once
		}
		if k.Debug {
			slog.Info("kuda response", "service", service, "status", res.StatusCode, "body", string(raw))
		}
		out, _ := decodeAny(raw).(map[string]any)
		if out == nil {
			return nil, fmt.Errorf("kuda %s: HTTP %d, unreadable body", service, res.StatusCode)
		}
		if res.StatusCode >= 500 {
			return out, fmt.Errorf("kuda %s: HTTP %d", service, res.StatusCode)
		}
		return out, nil
	}
	return nil, fmt.Errorf("kuda %s: unauthorised", service)
}

// ok reads the envelope's status flag.
func ok(res map[string]any) bool {
	b, _ := find(res, "status").(bool)
	return b
}

func message(res map[string]any) string {
	m, _ := find(res, "message").(string)
	return m
}

// ---------- collections ----------

func (k *Kuda) CreateCollection(ctx context.Context, ref, label string, amount int64, exp time.Time) (CollectionAccount, error) {
	reqRef := shortRef(ref)
	res, err := k.call(ctx, "ADMIN_CREATE_DYNAMIC_COLLECTION_ACCOUNT", reqRef, map[string]any{
		"amount": amount,
		// One transfer for the full amount. Kuda's guides don't say what it
		// does with a wrong amount here, so money/ still copes with whatever
		// gets through: a short payment is refunded when the window ends,
		// anything over is refunded straight away.
		"isFlexiblePayment": false,
		"accountName":       label,
		// All of it to our own account, the one refunds and payouts leave from.
		"remittingAccounts": []map[string]any{{"splitPercentage": 100, "accountNumber": k.AccountNumber}},
	})
	if err != nil {
		return CollectionAccount{}, err
	}
	acct, _ := find(res, "accountNumber").(string)
	if !ok(res) || acct == "" {
		return CollectionAccount{}, fmt.Errorf("kuda: couldn't create collection account: %s", message(res))
	}
	name, _ := find(res, "accountName").(string)
	if name == "" {
		name = label
	}
	return CollectionAccount{
		Provider: "kuda", AccountNumber: acct, AccountName: name, BankName: "Kuda MFB",
		AmountKobo: amount, ExpiresAt: exp, ProviderRef: reqRef,
	}, nil
}

// CollectionReceived returns the total received, or -1 if Kuda's answer
// can't be read with confidence.
func (k *Kuda) CollectionReceived(ctx context.Context, providerRef, acct string) (int64, error) {
	res, err := k.call(ctx, "DYNAMIC_COLLECTION_ACCOUNT_TSQ", shortRef("tsq:"+providerRef+newSuffix(k)), map[string]any{
		"accountCreationRequestRef": providerRef,
		"accountNumber":             acct,
	})
	if err != nil {
		return -1, err
	}
	if !ok(res) {
		return -1, fmt.Errorf("kuda tsq: %s", message(res))
	}
	// Kuda's sample shows "totalAmountReceived": "5000.00", a naira figure
	// with decimals, unlike the kobo amounts elsewhere. Read strings with a
	// decimal point as naira; anything else is ambiguous, so say "unknown".
	switch v := find(res, "totalAmountReceived").(type) {
	case string:
		if strings.Contains(v, ".") {
			n, err := strconv.ParseFloat(v, 64)
			if err == nil {
				return int64(math.Round(n * 100)), nil
			}
		}
	}
	return -1, nil
}

// ParseWebhook checks Kuda's username/password headers and returns inbound
// credits and reversals of our transfers. Debits (our transfers leaving) are
// ignored: the transfer's own answer and the status query cover those.
func (k *Kuda) ParseWebhook(r *http.Request) (Webhook, error) {
	var out Webhook
	if k.WebhookUsername == "" || k.WebhookPassword == "" {
		return out, ErrNotConfigured
	}
	pass, err := base64.StdEncoding.DecodeString(r.Header.Get("password"))
	if err != nil ||
		subtle.ConstantTimeCompare([]byte(r.Header.Get("username")), []byte(k.WebhookUsername)) != 1 ||
		subtle.ConstantTimeCompare(pass, []byte(k.WebhookPassword)) != 1 {
		return out, ErrBadWebhook
	}
	raw, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		return out, err
	}
	if k.Debug {
		slog.Info("kuda webhook", "body", string(raw))
	}
	v := decodeAny(raw)
	if v == nil {
		return out, errors.New("webhook body is not JSON")
	}
	items, isList := v.([]any)
	if !isList {
		items = []any{v}
	}
	for _, it := range items {
		typ, _ := find(it, "transactionType").(string)
		clientRef, _ := find(it, "clientRequestRef").(string)
		if strings.EqualFold(typ, "reversal") {
			if clientRef == "" {
				slog.Warn("kuda: a reversal without our reference; look for it in the Kuda dashboard")
				continue
			}
			out.Reversed = append(out.Reversed, clientRef)
			continue
		}
		if !strings.EqualFold(typ, "credit") {
			continue
		}
		// For dynamic accounts Kuda puts the dynamic account number in
		// originalRecipientAccount; accountNumber can be our main account.
		acct, _ := find(it, "originalRecipientAccount").(string)
		if acct == "" {
			acct, _ = find(it, "accountNumber").(string)
		}
		ref, _ := find(it, "transactionReference").(string)
		if ref == "" {
			ref, _ = find(it, "sessionId").(string)
		}
		amount := payerAmount(toKobo(find(it, "amount")), find(it, "originalAmount"))
		if acct == "" || ref == "" || amount <= 0 {
			continue
		}
		out.Deposits = append(out.Deposits, Deposit{TxnID: ref, AccountNumber: acct, AmountKobo: amount, ClientRef: clientRef})
	}
	return out, nil
}

// ---------- banks and transfers ----------

func (k *Kuda) Banks(ctx context.Context) ([]Bank, error) {
	k.mu.Lock()
	if len(k.banks) > 0 && time.Since(k.banksAt) < 24*time.Hour {
		b := k.banks
		k.mu.Unlock()
		return b, nil
	}
	k.mu.Unlock()
	res, err := k.call(ctx, "BANK_LIST", shortRef("banks"+newSuffix(k)), map[string]any{})
	if err != nil {
		return nil, err
	}
	var banks []Bank
	walk(res, func(m map[string]any) {
		code, _ := getCI(m, "bankCode").(string)
		name, _ := getCI(m, "bankName").(string)
		if code != "" && name != "" {
			banks = append(banks, Bank{Code: code, Name: name})
		}
	})
	if len(banks) == 0 {
		return nil, fmt.Errorf("kuda: bank list empty: %s", message(res))
	}
	k.mu.Lock()
	k.banks, k.banksAt = banks, time.Now()
	k.mu.Unlock()
	return banks, nil
}

type enquiry struct{ name, session string }

func (k *Kuda) nameEnquiry(ctx context.Context, bankCode, acct string) (enquiry, error) {
	res, err := k.call(ctx, "NAME_ENQUIRY", shortRef("ne"+acct+newSuffix(k)), map[string]any{
		"beneficiaryAccountNumber": acct,
		"beneficiaryBankCode":      bankCode,
	})
	if err != nil {
		return enquiry{}, err
	}
	name, _ := find(res, "beneficiaryName").(string)
	if !ok(res) || name == "" {
		return enquiry{}, ErrAccountNotFound
	}
	sess, _ := find(res, "sessionID", "nameEnquiryID", "nameEnquirySessionID").(string)
	return enquiry{name: name, session: sess}, nil
}

func (k *Kuda) ResolveAccount(ctx context.Context, bankCode, acct string) (string, error) {
	e, err := k.nameEnquiry(ctx, bankCode, acct)
	return e.name, err
}

func (k *Kuda) Transfer(ctx context.Context, t TransferRequest) (string, error) {
	if k.AccountNumber == "" {
		return "", fmt.Errorf("%w: KUDA_ACCOUNT_NUMBER is not set", ErrNotConfigured)
	}
	// Name enquiry right before every transfer, as Kuda requires; it also
	// catches an account that was closed since it was saved.
	e, err := k.nameEnquiry(ctx, t.BankCode, t.AccountNumber)
	if err != nil {
		return "", err
	}
	if t.AccountName != "" && !sameName(e.name, t.AccountName) {
		return "", fmt.Errorf("the account is now in the name %s, not %s; they need to add their bank account again", e.name, t.AccountName)
	}
	ref := shortRef(t.Reference)
	data := map[string]any{
		"beneficiaryAccount":  t.AccountNumber,
		"beneficiaryBankCode": t.BankCode,
		"beneficiaryName":     e.name,
		"clientAccountNumber": k.AccountNumber,
		"amount":              strconv.FormatInt(t.AmountKobo, 10),
		"narration":           t.Narration,
		"senderName":          "Transporter",
	}
	if e.session != "" {
		data["nameEnquirySessionID"] = e.session
	}
	res, err := k.call(ctx, "SINGLE_FUND_TRANSFER", ref, data)
	if errors.Is(err, ErrNotConfigured) {
		return "", err
	}
	if err != nil {
		// Network trouble after sending: the money may have moved. Treat as
		// pending and let the status query decide.
		return ref, ErrTransferPending
	}
	code := responseCode(res)
	switch {
	case code == "00":
		return ref, nil
	case finalNo[code]:
		return "", fmt.Errorf("%w (%s): %s", ErrTransferRefused, code, message(res))
	}
	slog.Info("kuda: transfer not final yet", "ref", ref, "code", code, "message", message(res))
	return ref, ErrTransferPending
}

// finalNo are the codes that surely mean no money moved: 51 from Kuda's guides,
// the rest from the interbank (NIP) list Kuda passes on. Anything else is
// treated as unclear.
var finalNo = map[string]bool{
	"03": true, "05": true, "07": true, "08": true, "12": true, "13": true, "14": true,
	"51": true, "57": true, "58": true, "61": true,
}

func responseCode(v any) string {
	c, _ := find(v, "responseCode").(string)
	return strings.ToLower(strings.TrimSpace(c))
}

// sameName ignores case, order and punctuation.
func sameName(a, b string) bool {
	words := func(s string) []string {
		w := strings.FieldsFunc(strings.ToUpper(s), func(r rune) bool { return !unicode.IsLetter(r) })
		slices.Sort(w)
		return w
	}
	return slices.Equal(words(a), words(b))
}

func (k *Kuda) TransferStatus(ctx context.Context, ref string) (TransferState, error) {
	res, err := k.call(ctx, "TRANSACTION_STATUS_QUERY", shortRef("tsq"+ref+newSuffix(k)), map[string]any{
		"isThirdPartyBankTransfer":    false,
		"transactionRequestReference": shortRef(ref),
	})
	if err != nil {
		return TransferPending, err
	}
	// Look inside "data": the envelope's own "status" is just true/false.
	inner := getCI(res, "data")
	code := responseCode(inner)
	if code == "" {
		code = responseCode(res)
	}
	status := strings.ToLower(fmt.Sprint(find(inner, "transactionStatus", "status")))
	switch {
	// Before the code: 00 can mean that the question was answered.
	case status == "reversed" || status == "failed" || status == "declined" || finalNo[code]:
		return TransferFailed, nil
	case status == "pending" || status == "processing":
		return TransferPending, nil
	case code == "00" || status == "successful" || status == "success":
		return TransferSent, nil
	case code == "k25":
		return TransferNotFound, nil
	}
	if code != "01" && code != "91" && code != "k91" {
		slog.Warn("kuda: a transfer status we don't know", "ref", shortRef(ref), "code", code, "status", status, "message", message(res))
	}
	return TransferPending, nil
}

// Balance is what our Kuda account can pay out now, in kobo.
func (k *Kuda) Balance(ctx context.Context) (int64, error) {
	res, err := k.call(ctx, "ADMIN_RETRIEVE_MAIN_ACCOUNT_BALANCE", shortRef("balance"+newSuffix(k)), map[string]any{})
	if err != nil {
		return 0, err
	}
	v := find(res, "withdrawableBalance", "availableBalance")
	if !ok(res) || v == nil {
		return 0, fmt.Errorf("kuda balance: %s", message(res))
	}
	return toKobo(v), nil
}

// ---------- helpers ----------

// shortRef turns our long references ("payout:trip:<uuid>") into the kind Kuda
// asks for: short, letters and digits only. The same one always gives the same
// answer, which is what lets Kuda spot a repeat.
func shortRef(ref string) string {
	sum := sha256.Sum256([]byte(ref))
	return "TR" + base32.StdEncoding.EncodeToString(sum[:])[:18]
}

func newSuffix(k *Kuda) string {
	if k.refSuffix != nil {
		return k.refSuffix()
	}
	return strconv.FormatInt(time.Now().UnixNano(), 36)
}

func decodeAny(raw []byte) any {
	var v any
	dec := json.NewDecoder(bytes.NewReader(raw))
	dec.UseNumber()
	if dec.Decode(&v) != nil {
		return nil
	}
	return v
}

func getCI(m map[string]any, key string) any {
	if v, ok := m[key]; ok {
		return v
	}
	for k, v := range m {
		if strings.EqualFold(k, key) {
			return v
		}
	}
	return nil
}

// find returns the first value for any of keys, searching breadth-first
// through nested objects (Kuda nests some answers as data.Data.Field).
func find(v any, keys ...string) any {
	queue := []any{v}
	for len(queue) > 0 {
		cur := queue[0]
		queue = queue[1:]
		m, isMap := cur.(map[string]any)
		if !isMap {
			continue
		}
		for _, key := range keys {
			if x := getCI(m, key); x != nil {
				if n, isNum := x.(json.Number); isNum {
					return n.String()
				}
				return x
			}
		}
		for _, child := range m {
			if _, isMap := child.(map[string]any); isMap {
				queue = append(queue, child)
			}
		}
	}
	return nil
}

// walk visits every object in v, including inside arrays.
func walk(v any, fn func(map[string]any)) {
	switch t := v.(type) {
	case map[string]any:
		fn(t)
		for _, c := range t {
			walk(c, fn)
		}
	case []any:
		for _, c := range t {
			walk(c, fn)
		}
	}
}

// payerAmount returns what the payer actually sent. Kuda's "amount" (kobo)
// can be net of the collection fee; "originalAmount" is before the fee but
// its unit isn't documented (a decimal, possibly naira). Accept it only if,
// read as kobo or as naira, it lands just above the net amount (fees are
// capped well under 5%); otherwise fall back to the net amount.
// CONFIRM IN SANDBOX with KUDA_DEBUG=1.
func payerAmount(net int64, original any) int64 {
	o := toKobo(original)
	if o <= 0 || net <= 0 {
		return net
	}
	for _, c := range []int64{o, o * 100} {
		if c >= net && c <= net+net/20+50000 {
			return c
		}
	}
	return net
}

// toKobo reads an amount Kuda sends in kobo, as a number or a string.
func toKobo(v any) int64 {
	switch t := v.(type) {
	case string:
		if f, err := strconv.ParseFloat(t, 64); err == nil {
			return int64(math.Round(f))
		}
	case json.Number:
		if f, err := t.Float64(); err == nil {
			return int64(math.Round(f))
		}
	case float64:
		return int64(math.Round(t))
	}
	return 0
}
