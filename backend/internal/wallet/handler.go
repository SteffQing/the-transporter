package wallet

import (
	"net/http"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc: svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/wallet", g.User(httpx.Handler(h.get)))
	mux.Handle("GET /v1/wallet/entries", g.User(httpx.Handler(h.entries)))
	mux.Handle("POST /v1/wallet/virtual-account", g.User(httpx.Handler(h.virtualAccount)))
	// Called by the payment provider, not the app. Authenticity is checked
	// inside the provider's ParseWebhook.
	mux.Handle("POST /v1/webhooks/payments", httpx.Handler(h.webhook))
}

func (h *Handler) get(w http.ResponseWriter, r *http.Request) error {
	id := httpx.Caller(r.Context()).UserID
	bal, err := h.svc.Balance(r.Context(), id)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]int64{"balance_kobo": bal})
}

func (h *Handler) entries(w http.ResponseWriter, r *http.Request) error {
	es, err := h.svc.Entries(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"entries": es})
}

func (h *Handler) virtualAccount(w http.ResponseWriter, r *http.Request) error {
	va, err := h.svc.VirtualAccount(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, va)
}

func (h *Handler) webhook(w http.ResponseWriter, r *http.Request) error {
	if err := h.svc.HandleWebhook(r); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "ok"})
}
