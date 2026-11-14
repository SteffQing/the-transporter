package payment

import (
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

// fakeKuda answers like Kuda's guides describe. pascal switches the casing
// of response fields, since the guides and older SDKs disagree.
type fakeKuda struct {
	pascal     bool
	tokens     int
	expireOnce bool
	transferRC string
	tsqRC      string
	got        []map[string]any
}

func (f *fakeKuda) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path == "/v2.1/Account/GetToken" {
		f.tokens++
		io.WriteString(w, "jwt-token-"+string(rune('0'+f.tokens)))
		return
	}
	if !strings.HasPrefix(r.Header.Get("Authorization"), "Bearer jwt-token-") {
		w.WriteHeader(401)
		return
	}
	if f.expireOnce {
		f.expireOnce = false
		w.WriteHeader(401)
		return
	}
	var req map[string]any
	json.NewDecoder(r.Body).Decode(&req)
	f.got = append(f.got, req)
	k := func(s string) string {
		if f.pascal {
			return strings.ToUpper(s[:1]) + s[1:]
		}
		return s
	}
	var data any
	switch req["serviceType"] {
	case "ADMIN_CREATE_DYNAMIC_COLLECTION_ACCOUNT":
		data = map[string]any{k("accountNumber"): "3020000000", k("accountName"): "Booking abc"}
	case "DYNAMIC_COLLECTION_ACCOUNT_TSQ":
		data = map[string]any{k("totalAmountReceived"): "5000.00"}
	case "BANK_LIST":
		data = map[string]any{k("banks"): []any{
			map[string]any{k("bankCode"): "999129", k("bankName"): "Kuda"},
			map[string]any{k("bankCode"): "000014", k("bankName"): "Access Bank"},
		}}
	case "NAME_ENQUIRY":
		inner := map[string]any{k("beneficiaryName"): "OLATUNDE STEPHEN", k("sessionID"): "sess-1"}
		if f.pascal {
			data = map[string]any{"Data": inner} // older shape: data.Data.Field
		} else {
			data = inner
		}
	case "SINGLE_FUND_TRANSFER":
		data = map[string]any{k("responseCode"): f.transferRC}
	case "TRANSACTION_STATUS_QUERY":
		data = map[string]any{k("responseCode"): f.tsqRC}
	}
	json.NewEncoder(w).Encode(map[string]any{"status": true, "message": "ok", "data": data})
}

func newKuda(t *testing.T, f *fakeKuda) *Kuda {
	srv := httptest.NewServer(f)
	t.Cleanup(srv.Close)
	return &Kuda{BaseURL: srv.URL + "/v2.1", Email: "a@b.ng", APIKey: "key", AccountNumber: "2000000000",
		WebhookUsername: "hook", WebhookPassword: "secret", refSuffix: func() string { return "x" }}
}

func TestKudaCollection(t *testing.T) {
	for _, pascal := range []bool{false, true} {
		f := &fakeKuda{pascal: pascal}
		k := newKuda(t, f)
		ctx := context.Background()
		acct, err := k.CreateCollection(ctx, "booking:1234-abcd", "Booking 1234", 1300000, time.Now().Add(time.Hour))
		if err != nil || acct.AccountNumber != "3020000000" || acct.ProviderRef != "booking1234abcd" {
			t.Fatalf("create (pascal=%v): %+v %v", pascal, acct, err)
		}
		d := f.got[0]["data"].(map[string]any)
		if d["isFlexiblePayment"] != false || d["amount"].(float64) != 1300000 {
			t.Fatalf("create request: %v", d)
		}
		got, err := k.CollectionReceived(ctx, acct.ProviderRef, acct.AccountNumber)
		if err != nil || got != 500000 {
			t.Fatalf("tsq: %d %v (want 500000 kobo from \"5000.00\")", got, err)
		}
	}
}

func TestKudaTokenRefreshOn401(t *testing.T) {
	f := &fakeKuda{}
	k := newKuda(t, f)
	if _, err := k.Banks(context.Background()); err != nil {
		t.Fatal(err)
	}
	f.expireOnce = true
	k.banks = nil
	if _, err := k.Banks(context.Background()); err != nil || f.tokens != 2 {
		t.Fatalf("want a fresh token after 401: tokens=%d err=%v", f.tokens, err)
	}
}

func TestKudaBanksAndNameEnquiry(t *testing.T) {
	for _, pascal := range []bool{false, true} {
		k := newKuda(t, &fakeKuda{pascal: pascal})
		banks, err := k.Banks(context.Background())
		if err != nil || len(banks) != 2 || banks[1].Code != "000014" {
			t.Fatalf("banks (pascal=%v): %v %v", pascal, banks, err)
		}
		name, err := k.ResolveAccount(context.Background(), "999129", "2000000001")
		if err != nil || name != "OLATUNDE STEPHEN" {
			t.Fatalf("name enquiry (pascal=%v): %q %v", pascal, name, err)
		}
	}
}

func TestKudaTransferCodes(t *testing.T) {
	cases := []struct {
		rc      string
		wantErr error
		failed  bool
	}{
		{"00", nil, false},
		{"01", ErrTransferPending, false},
		{"k91", ErrTransferPending, false},
		{"k26", ErrTransferPending, false},
		{"51", nil, true},
	}
	for _, c := range cases {
		f := &fakeKuda{transferRC: c.rc}
		k := newKuda(t, f)
		_, err := k.Transfer(context.Background(), TransferRequest{Reference: "payout:trip:9", BankCode: "999129", AccountNumber: "2000000001", AmountKobo: 50000, Narration: "x"})
		switch {
		case c.failed && (err == nil || errors.Is(err, ErrTransferPending)):
			t.Fatalf("rc %s: want a hard failure, got %v", c.rc, err)
		case !c.failed && !errors.Is(err, c.wantErr) && !(c.wantErr == nil && err == nil):
			t.Fatalf("rc %s: got %v want %v", c.rc, err, c.wantErr)
		}
		// Transfer must carry the name-enquiry session and our account.
		last := f.got[len(f.got)-1]["data"].(map[string]any)
		if last["nameEnquirySessionID"] != "sess-1" || last["clientAccountNumber"] != "2000000000" || last["amount"] != "50000" {
			t.Fatalf("transfer request: %v", last)
		}
	}
}

func TestKudaTransferStatus(t *testing.T) {
	for rc, want := range map[string]TransferState{"00": TransferSent, "01": TransferPending, "06": TransferFailed} {
		k := newKuda(t, &fakeKuda{tsqRC: rc})
		got, err := k.TransferStatus(context.Background(), "payout:trip:9")
		if err != nil || got != want {
			t.Fatalf("tsq rc %s: %v %v", rc, got, err)
		}
	}
}

func TestKudaWebhook(t *testing.T) {
	k := newKuda(t, &fakeKuda{})
	body := `{"eventType":"Transaction.Notification","amount":650000,"transactionReference":"KUDA-1","accountNumber":"3020000000",
		"transactionType":"Credit","sessionId":"s1","someNewField":"ignored"}`
	req := func(user, pass string) *http.Request {
		r := httptest.NewRequest("POST", "/v1/webhooks/payments", strings.NewReader(body))
		r.Header.Set("username", user)
		r.Header.Set("password", base64.StdEncoding.EncodeToString([]byte(pass)))
		return r
	}
	if _, err := k.ParseWebhook(req("hook", "wrong")); !errors.Is(err, ErrBadWebhook) {
		t.Fatalf("bad password accepted: %v", err)
	}
	ds, err := k.ParseWebhook(req("hook", "secret"))
	if err != nil || len(ds) != 1 || ds[0].AmountKobo != 650000 || ds[0].TxnID != "KUDA-1" {
		t.Fatalf("deposit: %+v %v", ds, err)
	}
	debit := strings.Replace(body, "Credit", "Debit", 1)
	r := httptest.NewRequest("POST", "/", strings.NewReader(debit))
	r.Header.Set("username", "hook")
	r.Header.Set("password", base64.StdEncoding.EncodeToString([]byte("secret")))
	if ds, _ := k.ParseWebhook(r); len(ds) != 0 {
		t.Fatalf("debits must be ignored: %+v", ds)
	}
}

func TestKudaWebhookDynamicAccountFields(t *testing.T) {
	k := newKuda(t, &fakeKuda{})
	// Main account in accountNumber, dynamic account in originalRecipientAccount,
	// net amount after a N50 fee, originalAmount in naira.
	body := `{"transactionType":"Credit","transactionReference":"T9","accountNumber":"2000000000",
		"originalRecipientAccount":"3020000000","amount":"1295000","originalAmount":13000.00,"clientRequestRef":"booking1"}`
	r := httptest.NewRequest("POST", "/", strings.NewReader(body))
	r.Header.Set("username", "hook")
	r.Header.Set("password", base64.StdEncoding.EncodeToString([]byte("secret")))
	ds, err := k.ParseWebhook(r)
	if err != nil || len(ds) != 1 {
		t.Fatal(ds, err)
	}
	d := ds[0]
	if d.AccountNumber != "3020000000" || d.AmountKobo != 1300000 || d.ClientRef != "booking1" {
		t.Fatalf("got %+v", d)
	}
}

func TestPayerAmount(t *testing.T) {
	cases := []struct {
		net  int64
		orig any
		want int64
	}{
		{1295000, "13000.00", 1300000}, // naira, fee deducted
		{1295000, "1300000", 1300000},  // kobo, fee deducted
		{1300000, nil, 1300000},        // no original
		{1300000, "99", 1300000},       // nonsense: keep net
	}
	for _, c := range cases {
		if got := payerAmount(c.net, c.orig); got != c.want {
			t.Errorf("payerAmount(%d, %v) = %d, want %d", c.net, c.orig, got, c.want)
		}
	}
}
