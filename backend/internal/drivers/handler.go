// Package drivers covers driver onboarding (vehicle details) and admin
// approval. Checks themselves live in the verification package.
package drivers

import (
	"net/http"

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
	mux.Handle("GET /v1/driver/vehicles", g.Driver(httpx.Handler(h.vehicles)))
	mux.Handle("POST /v1/driver/vehicles", g.Driver(httpx.Handler(h.addVehicle)))
	mux.Handle("DELETE /v1/driver/vehicles/{id}", g.Driver(httpx.Handler(h.deleteVehicle)))

	mux.Handle("GET /v1/admin/drivers", g.Admin(httpx.Handler(h.adminList)))
	mux.Handle("POST /v1/admin/drivers", g.Admin(httpx.Handler(h.adminList))) // the same list, searched
	mux.Handle("GET /v1/admin/drivers/low-rated", g.Admin(httpx.Handler(h.lowRated)))
	mux.Handle("POST /v1/admin/drivers/{id}/approve", g.Admin(httpx.Handler(h.approve)))
	mux.Handle("POST /v1/admin/drivers/{id}/suspend", g.Admin(httpx.Handler(h.suspend)))
}

func (h *Handler) apply(w http.ResponseWriter, r *http.Request) error {
	var in VehicleInput
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	v, err := in.Clean()
	if err != nil {
		return err
	}
	d := Driver{
		UserID:       httpx.Caller(r.Context()).UserID,
		VehicleMake:  v.VehicleMake,
		VehicleModel: v.VehicleModel,
		VehicleColor: v.VehicleColor,
		PlateNumber:  v.PlateNumber,
		Seats:        v.Seats,
		VehicleType:  v.VehicleType,
	}
	if err := h.store.Apply(r.Context(), d); err != nil {
		return err
	}
	// The access token still says "rider": the app should call /v1/auth/refresh now.
	return httpx.JSON(w, http.StatusAccepted, map[string]string{"status": "pending", "next": "refresh your session"})
}

func (h *Handler) vehicles(w http.ResponseWriter, r *http.Request) error {
	vs, err := h.store.Vehicles(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"vehicles": vs})
}

func (h *Handler) addVehicle(w http.ResponseWriter, r *http.Request) error {
	var in VehicleInput
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	v, err := in.Clean()
	if err != nil {
		return err
	}
	saved, err := h.store.AddVehicle(r.Context(), httpx.Caller(r.Context()).UserID, v)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, map[string]any{"vehicle": saved})
}

func (h *Handler) deleteVehicle(w http.ResponseWriter, r *http.Request) error {
	if err := h.store.DeleteVehicle(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id")); err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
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
