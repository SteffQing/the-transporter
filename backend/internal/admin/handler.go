// Package admin serves the dashboard's overview, its people (list, search, one
// person's page, blocking), the money list and its download, the activity log
// and who the admins are. Other actions, such as
// approving drivers, live with their own features.
package admin

import (
	"net/http"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
)

type Handler struct {
	store         *store
	commissionPct int64
}

func NewHandler(pool *pgxpool.Pool, commissionPct int64) *Handler {
	return &Handler{store: &store{pool}, commissionPct: commissionPct}
}

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/admin/overview", g.Admin(httpx.Handler(h.overview)))
	mux.Handle("GET /v1/admin/users", g.Admin(httpx.Handler(h.users)))
	mux.Handle("GET /v1/admin/money", g.Admin(httpx.Handler(h.money)))
	// The same lists, searched: a POST keeps names out of URLs.
	mux.Handle("POST /v1/admin/users", g.Admin(httpx.Handler(h.users)))
	mux.Handle("POST /v1/admin/money", g.Admin(httpx.Handler(h.money)))
	mux.Handle("GET /v1/admin/money.csv", g.SuperAdmin(httpx.Handler(h.moneyCSV)))
	mux.Handle("GET /v1/admin/activity", g.SuperAdmin(httpx.Handler(h.activity)))
	mux.Handle("POST /v1/admin/activity", g.SuperAdmin(httpx.Handler(h.activity)))
	mux.Handle("POST /v1/admin/search", g.Admin(httpx.Handler(h.search)))
	mux.Handle("GET /v1/admin/people/{id}", g.Admin(httpx.Handler(h.person)))
	mux.Handle("POST /v1/admin/people/{id}/block", g.Admin(httpx.Handler(h.block)))
	mux.Handle("POST /v1/admin/people/{id}/unblock", g.Admin(httpx.Handler(h.unblock)))
	mux.Handle("GET /v1/admin/rules", g.Admin(httpx.Handler(h.rules)))
	mux.Handle("POST /v1/admin/rules", g.SuperAdmin(httpx.Handler(h.saveRules)))
	mux.Handle("GET /v1/admin/admins", g.SuperAdmin(httpx.Handler(h.admins)))
	mux.Handle("POST /v1/admin/admins", g.SuperAdmin(httpx.Handler(h.addAdmin)))
	mux.Handle("PUT /v1/admin/admins/{id}", g.SuperAdmin(httpx.Handler(h.changeAdmin)))
	mux.Handle("DELETE /v1/admin/admins/{id}", g.SuperAdmin(httpx.Handler(h.removeAdmin)))
}

type overview struct {
	Money  Money      `json:"money"`
	People People     `json:"people"`
	Trips  Trips      `json:"trips"`
	Daily  []Day      `json:"daily"`
	Recent []Movement `json:"recent"` // latest money in and out
	Backup Backup     `json:"backup"`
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
	if o.Trips, err = h.store.trips(ctx); err != nil {
		return err
	}
	if o.Daily, err = h.store.daily(ctx, 14); err != nil {
		return err
	}
	if o.Recent, err = h.store.movements(ctx, "", "", listing.Cursor{}, 8); err != nil {
		return err
	}
	if o.Backup, err = h.store.backup(ctx); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, o)
}

func (h *Handler) users(w http.ResponseWriter, r *http.Request) error {
	q, err := listing.Read(r, "role")
	if err != nil {
		return err
	}
	us, next, err := h.store.users(r.Context(), q)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"users": us, "next": next})
}

func (h *Handler) money(w http.ResponseWriter, r *http.Request) error {
	q, err := listing.Read(r, "")
	if err != nil {
		return err
	}
	ms, err := h.store.movements(r.Context(), "", q.Q, q.After, listing.PageSize+1)
	if err != nil {
		return err
	}
	ms, next := listing.Cut(ms, func(m Movement) listing.Cursor { return listing.Cursor{At: m.At, ID: m.ID} })
	return httpx.JSON(w, http.StatusOK, map[string]any{"movements": ms, "next": next})
}
