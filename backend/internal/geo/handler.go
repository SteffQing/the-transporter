package geo

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strconv"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mapmode"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/places/search", g.User(httpx.Handler(h.search)))
	mux.Handle("GET /v1/places/reverse", g.User(httpx.Handler(h.reverse)))
}

func (h *Handler) reverse(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	lat, err1 := strconv.ParseFloat(q.Get("lat"), 64)
	lng, err2 := strconv.ParseFloat(q.Get("lng"), 64)
	if err1 != nil || err2 != nil || lat < -90 || lat > 90 || lng < -180 || lng > 180 {
		return httpx.BadRequest("lat and lng are required")
	}
	place, err := h.svc.Reverse(mapmode.FromRequest(r), lat, lng)
	if err != nil {
		return placeError(err)
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"place": place})
}

func (h *Handler) search(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	var lat, lng *float64
	if la, err := strconv.ParseFloat(q.Get("lat"), 64); err == nil {
		if ln, err := strconv.ParseFloat(q.Get("lng"), 64); err == nil {
			if la >= -90 && la <= 90 && ln >= -180 && ln <= 180 {
				lat, lng = &la, &ln
			}
		}
	}
	results, err := h.svc.Search(mapmode.FromRequest(r), q.Get("q"), lat, lng)
	if err != nil {
		return placeError(err)
	}
	if results == nil {
		results = []Place{}
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"results": results})
}

// placeError turns "no place source answered in time" into a retryable 503
// with a message the app can show instead of a generic 500.
func placeError(err error) error {
	if errors.Is(err, ErrUnavailable) {
		// The app only hears "try again"; the reason (quota, bad key, timeout) is for us.
		// A cancelled one is just someone still typing.
		if !errors.Is(err, context.Canceled) {
			slog.Warn("place lookup failed", "err", err)
		}
		return &httpx.Error{
			Status:  http.StatusServiceUnavailable,
			Code:    "geocoder_unavailable",
			Message: "Place search is having trouble right now. Try again.",
		}
	}
	return err
}
