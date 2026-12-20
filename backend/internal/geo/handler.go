package geo

import (
	"net/http"
	"strconv"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/places/search", g.User(httpx.Handler(h.search)))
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
	results, err := h.svc.Search(r.Context(), q.Get("q"), lat, lng)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"results": results})
}
