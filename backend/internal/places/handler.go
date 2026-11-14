package places

import (
	"net/http"
	"strconv"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	// Public: the landing page and apps can show points before sign-in.
	mux.Handle("GET /v1/pickup-points", httpx.Handler(h.list))
	mux.Handle("GET /v1/pickup-points/nearby", httpx.Handler(h.nearby))
	mux.Handle("GET /v1/quote", httpx.Handler(h.quote))

	mux.Handle("GET /v1/admin/pickup-points", g.Admin(httpx.Handler(h.adminList)))
	mux.Handle("POST /v1/admin/pickup-points", g.Admin(httpx.Handler(h.create)))
	mux.Handle("PUT /v1/admin/pickup-points/{id}", g.Admin(httpx.Handler(h.update)))
	mux.Handle("PUT /v1/admin/point-distances", g.Admin(httpx.Handler(h.upsertDistances)))
}

func (h *Handler) list(w http.ResponseWriter, r *http.Request) error {
	pts, err := h.svc.Store.List(r.Context(), r.URL.Query().Get("city"), false)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"points": pts})
}

func (h *Handler) adminList(w http.ResponseWriter, r *http.Request) error {
	pts, err := h.svc.Store.List(r.Context(), r.URL.Query().Get("city"), true)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"points": pts})
}

func (h *Handler) nearby(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	lat, err1 := strconv.ParseFloat(q.Get("lat"), 64)
	lng, err2 := strconv.ParseFloat(q.Get("lng"), 64)
	if err1 != nil || err2 != nil {
		return httpx.BadRequest("lat and lng are required")
	}
	pts, err := h.svc.Store.Nearby(r.Context(), lat, lng, 5)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"points": pts})
}

func (h *Handler) quote(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	from, err1 := strconv.ParseInt(q.Get("from"), 10, 64)
	to, err2 := strconv.ParseInt(q.Get("to"), 10, 64)
	if err1 != nil || err2 != nil {
		return httpx.BadRequest("from and to point ids are required")
	}
	seats := 1
	if s := q.Get("seats"); s != "" {
		n, err := strconv.Atoi(s)
		if err != nil {
			return httpx.BadRequest("seats must be a number")
		}
		seats = n
	}
	quote, err := h.svc.Quote(r.Context(), from, to, seats)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, quote)
}

func decodePoint(r *http.Request) (Point, error) {
	var p Point
	if err := httpx.Decode(r, &p); err != nil {
		return p, err
	}
	p.Name, p.City = strings.TrimSpace(p.Name), strings.TrimSpace(p.City)
	if p.Name == "" || p.City == "" {
		return p, httpx.BadRequest("name and city are required")
	}
	if p.Lat < -90 || p.Lat > 90 || p.Lng < -180 || p.Lng > 180 {
		return p, httpx.BadRequest("lat/lng out of range")
	}
	return p, nil
}

func (h *Handler) create(w http.ResponseWriter, r *http.Request) error {
	p, err := decodePoint(r)
	if err != nil {
		return err
	}
	p, err = h.svc.Store.Create(r.Context(), p)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, p)
}

func (h *Handler) update(w http.ResponseWriter, r *http.Request) error {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return httpx.BadRequest("invalid id")
	}
	p, err := decodePoint(r)
	if err != nil {
		return err
	}
	p.ID = id
	if err := h.svc.Store.Update(r.Context(), p); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, p)
}

func (h *Handler) upsertDistances(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Distances []Distance `json:"distances"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	for _, d := range in.Distances {
		if d.FromPointID == d.ToPointID || d.DistanceM <= 0 || d.DurationS <= 0 {
			return httpx.BadRequest("each distance needs two different points and positive values")
		}
	}
	if err := h.svc.Store.UpsertDistances(r.Context(), in.Distances); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]int{"saved": len(in.Distances)})
}
