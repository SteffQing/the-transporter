// Package drivers covers driver onboarding (vehicle details) and admin
// approval. Checks themselves live in the verification package.
package drivers

import (
	"net/http"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

type Handler struct{ store *Store }

func NewHandler(store *Store) *Handler { return &Handler{store: store} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	// Any signed-in user may apply; applying turns their account into a driver account.
	mux.Handle("POST /v1/driver/apply", g.User(httpx.Handler(h.apply)))
	mux.Handle("GET /v1/driver/me", g.Driver(httpx.Handler(h.me)))

	mux.Handle("GET /v1/admin/drivers", g.Admin(httpx.Handler(h.adminList)))
	mux.Handle("POST /v1/admin/drivers", g.Admin(httpx.Handler(h.adminList))) // the same list, searched
	mux.Handle("GET /v1/admin/drivers/low-rated", g.Admin(httpx.Handler(h.lowRated)))
	mux.Handle("POST /v1/admin/drivers/{id}/approve", g.Admin(httpx.Handler(h.approve)))
	mux.Handle("POST /v1/admin/drivers/{id}/suspend", g.Admin(httpx.Handler(h.suspend)))
}

func (h *Handler) apply(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		VehicleMake  string `json:"vehicle_make"`
		VehicleModel string `json:"vehicle_model"`
		VehicleColor string `json:"vehicle_color"`
		PlateNumber  string `json:"plate_number"`
		Seats        int    `json:"seats"`
		VehicleType  string `json:"vehicle_type"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if in.VehicleMake == "" || in.VehicleModel == "" || in.PlateNumber == "" {
		return httpx.BadRequest("vehicle_make, vehicle_model and plate_number are required")
	}
	vehicleType, err := CheckVehicle(in.VehicleType, in.Seats)
	if err != nil {
		return err
	}
	d := Driver{
		UserID:       httpx.Caller(r.Context()).UserID,
		VehicleMake:  strings.TrimSpace(in.VehicleMake),
		VehicleModel: strings.TrimSpace(in.VehicleModel),
		VehicleColor: strings.TrimSpace(in.VehicleColor),
		PlateNumber:  strings.ToUpper(strings.TrimSpace(in.PlateNumber)),
		Seats:        in.Seats,
		VehicleType:  vehicleType,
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
	return httpx.JSON(w, http.StatusOK, map[string]any{"driver": d})
}

func (h *Handler) adminList(w http.ResponseWriter, r *http.Request) error {
	q, err := listing.Read(r, "status")
	if err != nil {
		return err
	}
	ds, next, err := h.store.List(r.Context(), q)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"drivers": ds, "next": next})
}

func (h *Handler) lowRated(w http.ResponseWriter, r *http.Request) error {
	ds, err := h.store.LowRated(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"drivers": ds})
}

// approve also lifts a suspension.
func (h *Handler) approve(w http.ResponseWriter, r *http.Request) error {
	if err := h.store.Approve(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id")); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "approved"})
}

func (h *Handler) suspend(w http.ResponseWriter, r *http.Request) error {
	reason, err := restrict.DecodeReason(r)
	if err != nil {
		return err
	}
	if err := h.store.Suspend(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id"), reason); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "suspended"})
}
