package routing

import (
	"errors"
	"net/http"
	"strconv"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mapmode"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/routes/alternatives", g.User(httpx.Handler(h.alternatives)))
	mux.Handle("GET /v1/routes", g.User(httpx.Handler(h.route)))
}

func badCoord(lat, lng float64) bool {
	return lat < -90 || lat > 90 || lng < -180 || lng > 180
}

func (h *Handler) alternatives(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	num := func(k string) (float64, bool) {
		v, err := strconv.ParseFloat(q.Get(k), 64)
		return v, err == nil
	}
	fromLat, ok1 := num("from_lat")
	fromLng, ok2 := num("from_lng")
	toLat, ok3 := num("to_lat")
	toLng, ok4 := num("to_lng")
	if !ok1 || !ok2 || !ok3 || !ok4 {
		return httpx.BadRequest("from_lat, from_lng, to_lat and to_lng are required")
	}
	if badCoord(fromLat, fromLng) || badCoord(toLat, toLng) {
		return httpx.BadRequest("coordinates are out of range")
	}
	routes, err := h.svc.Alternatives(mapmode.FromRequest(r), fromLat, fromLng, toLat, toLng)
	if errors.Is(err, ErrNotConfigured) {
		return &httpx.Error{Status: http.StatusServiceUnavailable, Code: "routing_unavailable", Message: "routing isn't set up yet"}
	}
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"routes": routes})
}

func (h *Handler) route(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	num := func(k string) (float64, bool) {
		v, err := strconv.ParseFloat(q.Get(k), 64)
		return v, err == nil
	}
	fromLat, ok1 := num("from_lat")
	fromLng, ok2 := num("from_lng")
	toLat, ok3 := num("to_lat")
	toLng, ok4 := num("to_lng")
	if !ok1 || !ok2 || !ok3 || !ok4 {
		return httpx.BadRequest("from_lat, from_lng, to_lat and to_lng are required")
	}
	if badCoord(fromLat, fromLng) || badCoord(toLat, toLng) {
		return httpx.BadRequest("coordinates are out of range")
	}
	res, err := h.svc.Route(mapmode.FromRequest(r), fromLat, fromLng, toLat, toLng)
	if errors.Is(err, ErrNotConfigured) {
		return &httpx.Error{Status: http.StatusServiceUnavailable, Code: "routing_unavailable", Message: "routing isn't set up yet"}
	}
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, res)
}
