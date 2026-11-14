package trip

import (
	"context"
	"net/http"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("POST /v1/trips", g.User(httpx.Handler(h.request)))
	mux.Handle("GET /v1/trips", g.User(httpx.Handler(h.history)))
	mux.Handle("GET /v1/trips/{id}", g.User(httpx.Handler(h.get)))
	mux.Handle("POST /v1/trips/{id}/cancel", g.User(httpx.Handler(h.cancel)))

	mux.Handle("POST /v1/trips/{id}/accept", g.Driver(httpx.Handler(h.accept)))
	mux.Handle("POST /v1/trips/{id}/decline", g.Driver(httpx.Handler(h.decline)))
	mux.Handle("POST /v1/trips/{id}/arrived", g.Driver(httpx.Handler(h.driverAction(h.svc.Arrive))))
	mux.Handle("POST /v1/trips/{id}/start", g.Driver(httpx.Handler(h.driverAction(h.svc.Start))))
	mux.Handle("POST /v1/trips/{id}/complete", g.Driver(httpx.Handler(h.driverAction(h.svc.Complete))))

	mux.Handle("GET /v1/admin/trips", g.Admin(httpx.Handler(h.adminList)))
}

func (h *Handler) request(w http.ResponseWriter, r *http.Request) error {
	var in RequestInput
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	t, err := h.svc.Request(r.Context(), httpx.Caller(r.Context()).UserID, in)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, t)
}

func (h *Handler) history(w http.ResponseWriter, r *http.Request) error {
	ts, err := h.svc.History(r.Context(), httpx.Caller(r.Context()))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"trips": ts})
}

func (h *Handler) get(w http.ResponseWriter, r *http.Request) error {
	v, err := h.svc.Get(r.Context(), httpx.Caller(r.Context()), r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, v)
}

func (h *Handler) cancel(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Reason string `json:"reason"`
	}
	if r.ContentLength > 0 {
		if err := httpx.Decode(r, &in); err != nil {
			return err
		}
	}
	t, err := h.svc.Cancel(r.Context(), httpx.Caller(r.Context()), r.PathValue("id"), in.Reason)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, t)
}

func (h *Handler) accept(w http.ResponseWriter, r *http.Request) error {
	v, err := h.svc.Accept(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, v)
}

func (h *Handler) decline(w http.ResponseWriter, r *http.Request) error {
	if err := h.svc.Decline(httpx.Caller(r.Context()).UserID, r.PathValue("id")); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusNoContent, nil)
}

// driverAction adapts Arrive/Start/Complete, which share one signature.
func (h *Handler) driverAction(fn func(ctx context.Context, driverID, tripID string) (Trip, error)) httpx.Handler {
	return func(w http.ResponseWriter, r *http.Request) error {
		t, err := fn(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id"))
		if err != nil {
			return err
		}
		return httpx.JSON(w, http.StatusOK, t)
	}
}

func (h *Handler) adminList(w http.ResponseWriter, r *http.Request) error {
	ts, err := h.svc.AdminList(r.Context(), r.URL.Query().Get("status"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"trips": ts})
}
