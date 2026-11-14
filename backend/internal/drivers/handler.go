// Package drivers covers driver onboarding, going online/offline, location
// pings over HTTP, and admin approval.
package drivers

import (
	"net/http"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/dispatch"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct {
	store *Store
	index *dispatch.Index
}

func NewHandler(store *Store, index *dispatch.Index) *Handler {
	return &Handler{store: store, index: index}
}

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	// Any signed-in user may apply; applying turns their account into a driver account.
	mux.Handle("POST /v1/driver/apply", g.User(httpx.Handler(h.apply)))
	mux.Handle("GET /v1/driver/me", g.Driver(httpx.Handler(h.me)))
	mux.Handle("POST /v1/driver/online", g.Driver(httpx.Handler(h.online)))
	mux.Handle("POST /v1/driver/offline", g.Driver(httpx.Handler(h.offline)))
	// The app normally streams location over the WebSocket; this is the fallback.
	mux.Handle("POST /v1/driver/location", g.Driver(httpx.Handler(h.location)))

	mux.Handle("GET /v1/admin/drivers", g.Admin(httpx.Handler(h.adminList)))
	mux.Handle("POST /v1/admin/drivers/{id}/approve", g.Admin(httpx.Handler(h.setStatus("approved"))))
	mux.Handle("POST /v1/admin/drivers/{id}/suspend", g.Admin(httpx.Handler(h.setStatus("suspended"))))
}

func (h *Handler) apply(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		VehicleMake  string `json:"vehicle_make"`
		VehicleModel string `json:"vehicle_model"`
		VehicleColor string `json:"vehicle_color"`
		PlateNumber  string `json:"plate_number"`
		Seats        int    `json:"seats"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if in.VehicleMake == "" || in.VehicleModel == "" || in.PlateNumber == "" {
		return httpx.BadRequest("vehicle_make, vehicle_model and plate_number are required")
	}
	if in.Seats < 1 || in.Seats > 14 {
		return httpx.BadRequest("seats must be between 1 and 14")
	}
	d := Driver{
		UserID:       httpx.Caller(r.Context()).UserID,
		VehicleMake:  strings.TrimSpace(in.VehicleMake),
		VehicleModel: strings.TrimSpace(in.VehicleModel),
		VehicleColor: strings.TrimSpace(in.VehicleColor),
		PlateNumber:  strings.ToUpper(strings.TrimSpace(in.PlateNumber)),
		Seats:        in.Seats,
	}
	if err := h.store.Apply(r.Context(), d); err != nil {
		return err
	}
	// The access token still says "rider": the app should call /v1/auth/refresh now.
	return httpx.JSON(w, http.StatusAccepted, map[string]string{"status": "pending", "next": "refresh your session"})
}

func (h *Handler) me(w http.ResponseWriter, r *http.Request) error {
	d, err := h.store.Get(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"driver": d, "online": h.index.IsOnline(d.UserID)})
}

type latLng struct {
	Lat float64 `json:"lat"`
	Lng float64 `json:"lng"`
}

func (h *Handler) online(w http.ResponseWriter, r *http.Request) error {
	var in latLng
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	id := httpx.Caller(r.Context()).UserID
	d, err := h.store.Get(r.Context(), id)
	if err != nil {
		return err
	}
	if d.Status != "approved" {
		return httpx.Forbidden("your driver account is " + d.Status)
	}
	h.index.GoOnline(id, in.Lat, in.Lng)
	return httpx.JSON(w, http.StatusOK, map[string]bool{"online": true})
}

func (h *Handler) offline(w http.ResponseWriter, r *http.Request) error {
	h.index.GoOffline(httpx.Caller(r.Context()).UserID)
	return httpx.JSON(w, http.StatusOK, map[string]bool{"online": false})
}

func (h *Handler) location(w http.ResponseWriter, r *http.Request) error {
	var in latLng
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if !h.index.Update(httpx.Caller(r.Context()).UserID, in.Lat, in.Lng) {
		return httpx.Conflict("go online first")
	}
	return httpx.JSON(w, http.StatusNoContent, nil)
}

func (h *Handler) adminList(w http.ResponseWriter, r *http.Request) error {
	ds, err := h.store.ListByStatus(r.Context(), r.URL.Query().Get("status"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"drivers": ds})
}

func (h *Handler) setStatus(status string) httpx.Handler {
	return func(w http.ResponseWriter, r *http.Request) error {
		id := r.PathValue("id")
		if err := h.store.SetStatus(r.Context(), id, status); err != nil {
			return err
		}
		if status == "suspended" {
			h.index.GoOffline(id)
		}
		return httpx.JSON(w, http.StatusOK, map[string]string{"status": status})
	}
}
