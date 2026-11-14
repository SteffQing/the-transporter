// Package admin serves the dashboard's overview and people list. Actions
// (approve drivers, edit points) live with their own features.
package admin

import (
	"net/http"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// OnlineCounter reports how many drivers are online right now (dispatch.Index).
type OnlineCounter interface{ OnlineCount() int }

type Handler struct {
	store         *store
	online        OnlineCounter
	commissionPct int64
}

func NewHandler(pool *pgxpool.Pool, online OnlineCounter, commissionPct int64) *Handler {
	return &Handler{store: &store{pool}, online: online, commissionPct: commissionPct}
}

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/admin/overview", g.Admin(httpx.Handler(h.overview)))
	mux.Handle("GET /v1/admin/users", g.Admin(httpx.Handler(h.users)))
	mux.Handle("GET /v1/admin/ledger", g.Admin(httpx.Handler(h.ledger)))
}

type overview struct {
	Money  Money       `json:"money"`
	People People      `json:"people"`
	Trips  Trips       `json:"trips"`
	Daily  []Day       `json:"daily"`
	Ledger []LedgerRow `json:"ledger"`
}

func (h *Handler) overview(w http.ResponseWriter, r *http.Request) error {
	ctx := r.Context()
	var (
		o   overview
		err error
	)
	if o.Money, err = h.store.money(ctx, h.commissionPct); err != nil {
		return err
	}
	if o.People, err = h.store.people(ctx); err != nil {
		return err
	}
	o.People.DriversOnline = h.online.OnlineCount()
	if o.Trips, err = h.store.trips(ctx); err != nil {
		return err
	}
	if o.Daily, err = h.store.daily(ctx, 14); err != nil {
		return err
	}
	if o.Ledger, err = h.store.ledger(ctx, 8); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, o)
}

func (h *Handler) users(w http.ResponseWriter, r *http.Request) error {
	us, err := h.store.users(r.Context(), r.URL.Query().Get("role"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"users": us})
}

func (h *Handler) ledger(w http.ResponseWriter, r *http.Request) error {
	ls, err := h.store.ledger(r.Context(), 200)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"entries": ls})
}
