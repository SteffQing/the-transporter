package money

import (
	"context"
	"net/http"
	"strconv"
	"time"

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
	mux.Handle("GET /v1/admin/withdrawals", g.Admin(httpx.Handler(h.withdrawals)))
	mux.Handle("PUT /v1/admin/withdrawals/approval", g.SuperAdmin(httpx.Handler(h.setApproval)))
	mux.Handle("POST /v1/admin/withdrawals/{user_id}/approve", g.SuperAdmin(httpx.Handler(h.approve)))
	mux.Handle("POST /v1/admin/withdrawals/{user_id}/send-back", g.SuperAdmin(httpx.Handler(h.sendBack)))
	mux.Handle("POST /v1/admin/transfers/{id}/retry", g.SuperAdmin(httpx.Handler(h.retry)))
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

// withdraw only asks: an admin approves it before anything is sent, or the
// server does if automatic approval is on.
func (h *Handler) withdraw(w http.ResponseWriter, r *http.Request) error {
	id := httpx.Caller(r.Context()).UserID
	total, err := h.svc.Withdraw(r.Context(), id)
	if err != nil {
		return err
	}
	ts, err := h.svc.MyTransfers(r.Context(), id)
	if err != nil {
		return err
	}
	go h.svc.SendQueued(context.WithoutCancel(r.Context()))
	return httpx.JSON(w, http.StatusOK, map[string]any{"withdrawn_kobo": total, "transfers": ts})
}

func (h *Handler) withdrawals(w http.ResponseWriter, r *http.Request) error {
	ws, err := h.svc.Withdrawals(r.Context())
	if err != nil {
		return err
	}
	if !httpx.Caller(r.Context()).IsSuperAdmin() {
		for i := range ws {
			ws[i].AccountNumber = nil // last4 is enough to follow what is waiting
		}
	}
	approval, err := h.svc.Approval(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"withdrawals": ws, "approval": approval})
}

func (h *Handler) setApproval(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Auto *bool `json:"auto"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if in.Auto == nil {
		return httpx.BadRequest("say auto: true or false")
	}
	if err := h.svc.SetApproval(r.Context(), httpx.Caller(r.Context()).UserID, *in.Auto); err != nil {
		return err
	}
	a, err := h.svc.Approval(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"approval": a})
}

func (h *Handler) approve(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		TransferIDs      []int64   `json:"transfer_ids"`
		AccountUpdatedAt time.Time `json:"account_updated_at"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := h.svc.Approve(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("user_id"), in.TransferIDs, in.AccountUpdatedAt); err != nil {
		return err
	}
	go h.svc.SendQueued(context.WithoutCancel(r.Context()))
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "queued"})
}

func (h *Handler) sendBack(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		TransferIDs []int64 `json:"transfer_ids"`
		Note        string  `json:"note"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := h.svc.SendBack(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("user_id"), in.TransferIDs, in.Note); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "ready"})
}

func (h *Handler) retry(w http.ResponseWriter, r *http.Request) error {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return httpx.NotFound("transfer not found")
	}
	if err := h.svc.Retry(r.Context(), httpx.Caller(r.Context()).UserID, id); err != nil {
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
