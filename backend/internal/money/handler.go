package money

import (
	"context"
	"net/http"
	"strconv"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc: svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/banks", g.User(httpx.Handler(h.banks)))
	mux.Handle("GET /v1/me/bank-account", g.User(httpx.Handler(h.getAccount)))
	mux.Handle("PUT /v1/me/bank-account", g.User(httpx.Handler(h.setAccount)))
	mux.Handle("GET /v1/me/transfers", g.User(httpx.Handler(h.transfers)))
	mux.Handle("POST /v1/me/transfers/withdraw", g.User(httpx.Handler(h.withdraw)))
	mux.Handle("POST /v1/admin/transfers/{id}/retry", g.Admin(httpx.Handler(h.retry)))
	// Called by the bank, not the app. Authenticity is checked inside the
	// provider's ParseWebhook.
	mux.Handle("POST /v1/webhooks/payments", httpx.Handler(h.webhook))
}

func (h *Handler) banks(w http.ResponseWriter, r *http.Request) error {
	bs, err := h.svc.Banks(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"banks": bs})
}

func (h *Handler) getAccount(w http.ResponseWriter, r *http.Request) error {
	b, err := h.svc.BankAccount(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"bank_account": b})
}

func (h *Handler) setAccount(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		BankCode      string `json:"bank_code"`
		AccountNumber string `json:"account_number"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	b, err := h.svc.SetBankAccount(r.Context(), httpx.Caller(r.Context()).UserID, in.BankCode, in.AccountNumber)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"bank_account": b})
}

func (h *Handler) transfers(w http.ResponseWriter, r *http.Request) error {
	ts, err := h.svc.MyTransfers(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"transfers": ts})
}

// withdraw answers as soon as the money is queued; the worker sends it.
func (h *Handler) withdraw(w http.ResponseWriter, r *http.Request) error {
	id := httpx.Caller(r.Context()).UserID
	total, err := h.svc.Withdraw(r.Context(), id)
	if err != nil {
		return err
	}
	go h.svc.SendQueued(context.WithoutCancel(r.Context()))
	ts, err := h.svc.MyTransfers(r.Context(), id)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"withdrawn_kobo": total, "transfers": ts})
}

func (h *Handler) retry(w http.ResponseWriter, r *http.Request) error {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return httpx.NotFound("transfer not found")
	}
	if err := h.svc.Retry(r.Context(), id); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "queued"})
}

func (h *Handler) webhook(w http.ResponseWriter, r *http.Request) error {
	if err := h.svc.HandleWebhook(r); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "ok"})
}
