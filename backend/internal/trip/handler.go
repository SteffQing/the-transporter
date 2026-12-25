package trip

import (
	"context"
	"net/http"
	"strconv"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	// Passengers
	mux.Handle("GET /v1/trips/search", g.User(httpx.Handler(h.search)))
	mux.Handle("GET /v1/trips/nearby", g.User(httpx.Handler(h.nearby)))
	mux.Handle("GET /v1/trips/{id}", g.User(httpx.Handler(h.detail)))
	mux.Handle("POST /v1/trips/{id}/bookings", g.User(httpx.Handler(h.request)))
	mux.Handle("GET /v1/bookings", g.User(httpx.Handler(h.myBookings)))
	mux.Handle("GET /v1/bookings/{id}", g.User(httpx.Handler(h.booking)))
	mux.Handle("POST /v1/bookings/{id}/pay", g.User(httpx.Handler(h.pay)))
	mux.Handle("POST /v1/bookings/{id}/cancel", g.User(httpx.Handler(h.cancelBooking)))
	mux.Handle("POST /v1/bookings/{id}/rating", g.User(httpx.Handler(h.rate)))
	mux.Handle("POST /v1/bookings/{id}/share", g.User(httpx.Handler(h.share)))
	mux.Handle("POST /v1/bookings/{id}/share/stop", g.User(httpx.Handler(h.stopSharing)))
	mux.Handle("GET /v1/share/{token}", httpx.Handler(h.sharedTrip)) // public: the token is the key

	// Drivers
	mux.Handle("POST /v1/trips", g.Driver(httpx.Handler(h.publish)))
	mux.Handle("GET /v1/driver/trips", g.Driver(httpx.Handler(h.driverTrips)))
	mux.Handle("GET /v1/driver/fees", g.Driver(httpx.Handler(h.fees)))
	mux.Handle("GET /v1/trips/{id}/bookings", g.Driver(httpx.Handler(h.requests)))
	mux.Handle("POST /v1/bookings/{id}/approve", g.Driver(httpx.Handler(h.approve)))
	mux.Handle("POST /v1/bookings/{id}/decline", g.Driver(httpx.Handler(h.decline)))
	mux.Handle("POST /v1/bookings/{id}/board", g.Driver(httpx.Handler(h.board)))
	mux.Handle("POST /v1/bookings/{id}/no-show", g.Driver(httpx.Handler(h.noShow)))
	mux.Handle("POST /v1/trips/{id}/start", g.Driver(httpx.Handler(h.tripAction(h.svc.Start))))
	mux.Handle("POST /v1/trips/{id}/complete", g.Driver(httpx.Handler(h.tripAction(h.svc.Complete))))
	mux.Handle("POST /v1/trips/{id}/cancel", g.Driver(httpx.Handler(h.cancelTrip)))

	mux.Handle("GET /v1/admin/routes", g.Admin(httpx.Handler(h.adminRoutes)))
	mux.Handle("GET /v1/admin/trips", g.Admin(httpx.Handler(h.adminTrips)))
	mux.Handle("POST /v1/admin/trips/{id}/cancel", g.Admin(httpx.Handler(h.adminCancelTrip)))
	mux.Handle("GET /v1/admin/trips/{id}/bookings", g.Admin(httpx.Handler(h.adminTripBookings)))
	mux.Handle("POST /v1/admin/trips", g.Admin(httpx.Handler(h.adminTrips))) // the same list, searched
	mux.Handle("POST /v1/admin/bookings/{id}/cancel", g.Admin(httpx.Handler(h.adminCancelBooking)))
	mux.Handle("POST /v1/admin/bookings/{id}/refund-no-show-fee", g.SuperAdmin(httpx.Handler(h.adminRefundNoShowFee)))
}

func caller(r *http.Request) httpx.Identity { return httpx.Caller(r.Context()) }

func (h *Handler) search(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	num := func(k string) int64 { n, _ := strconv.ParseInt(q.Get(k), 10, 64); return n }
	fromLat, fromLng, err := coordPair(q.Get("from_lat"), q.Get("from_lng"), "from_lat", "from_lng")
	if err != nil {
		return err
	}
	toLat, toLng, err := coordPair(q.Get("to_lat"), q.Get("to_lng"), "to_lat", "to_lng")
	if err != nil {
		return err
	}
	results, err := h.svc.Search(r.Context(), SearchQuery{
		FromCity: q.Get("from_city"), ToCity: q.Get("to_city"),
		Date: q.Get("date"), Seats: int(num("seats")), SearchRadiusKm: int(num("search_radius_km")),
		FromLat: fromLat, FromLng: fromLng, ToLat: toLat, ToLng: toLng, PassengerID: caller(r).UserID,
	})
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"results": results})
}

func (h *Handler) nearby(w http.ResponseWriter, r *http.Request) error {
	q := r.URL.Query()
	lat, lng, err := coordPair(q.Get("lat"), q.Get("lng"), "lat", "lng")
	if err != nil {
		return err
	}
	if lat == nil || lng == nil {
		return httpx.BadRequest("lat and lng are required")
	}
	intParam := func(key string) int {
		n, _ := strconv.Atoi(q.Get(key))
		return n
	}
	results, err := h.svc.Nearby(r.Context(), caller(r).UserID, NearbyQuery{
		Lat: *lat, Lng: *lng, RadiusKm: intParam("radius_km"),
		Days: intParam("days"), Limit: intParam("limit"),
	})
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"results": results})
}

// coordPair parses an optional lat/lng pair; both empty means "not given".
func coordPair(latStr, lngStr, latName, lngName string) (*float64, *float64, error) {
	latStr, lngStr = strings.TrimSpace(latStr), strings.TrimSpace(lngStr)
	if latStr == "" && lngStr == "" {
		return nil, nil, nil
	}
	if latStr == "" || lngStr == "" {
		return nil, nil, httpx.BadRequest(latName + " and " + lngName + " must be given together")
	}
	lat, err1 := strconv.ParseFloat(latStr, 64)
	lng, err2 := strconv.ParseFloat(lngStr, 64)
	if err1 != nil || err2 != nil {
		return nil, nil, httpx.BadRequest(latName + " and " + lngName + " must be numbers")
	}
	return &lat, &lng, nil
}

func (h *Handler) detail(w http.ResponseWriter, r *http.Request) error {
	var boardM, alightM *int
	if b, err := strconv.Atoi(r.URL.Query().Get("board_m")); err == nil {
		boardM = &b
	}
	if a, err := strconv.Atoi(r.URL.Query().Get("alight_m")); err == nil {
		alightM = &a
	}
	d, err := h.svc.Detail(r.Context(), caller(r), r.PathValue("id"), boardM, alightM)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, d)
}

func (h *Handler) request(w http.ResponseWriter, r *http.Request) error {
	var in RequestInput
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	b, err := h.svc.Request(r.Context(), caller(r).UserID, r.PathValue("id"), in)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, b)
}

func (h *Handler) myBookings(w http.ResponseWriter, r *http.Request) error {
	bs, err := h.svc.MyBookings(r.Context(), caller(r).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"bookings": bs})
}

func (h *Handler) booking(w http.ResponseWriter, r *http.Request) error {
	b, err := h.svc.BookingDetail(r.Context(), caller(r), r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

func (h *Handler) pay(w http.ResponseWriter, r *http.Request) error {
	b, acct, err := h.svc.Pay(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"booking": b, "pay_to": acct})
}

type reasonIn struct {
	Reason string `json:"reason"`
}

func decodeReason(r *http.Request) (string, error) {
	var in reasonIn
	if r.ContentLength > 0 {
		if err := httpx.Decode(r, &in); err != nil {
			return "", err
		}
	}
	if len(in.Reason) > 300 {
		return "", httpx.BadRequest("reason can be at most 300 characters")
	}
	return in.Reason, nil
}

func (h *Handler) cancelBooking(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Reason     string `json:"reason"`
		RefundKobo *int64 `json:"refund_kobo"`
	}
	if r.ContentLength > 0 {
		if err := httpx.Decode(r, &in); err != nil {
			return err
		}
	}
	if len(in.Reason) > 300 {
		return httpx.BadRequest("reason can be at most 300 characters")
	}
	b, err := h.svc.CancelBooking(r.Context(), caller(r), r.PathValue("id"), in.Reason, in.RefundKobo)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

func (h *Handler) rate(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Stars   int    `json:"stars"`
		Comment string `json:"comment"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if len(in.Comment) > 500 {
		return httpx.BadRequest("comment can be at most 500 characters")
	}
	if err := h.svc.Rate(r.Context(), caller(r), r.PathValue("id"), in.Stars, in.Comment); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, map[string]string{"status": "thanks"})
}

func (h *Handler) publish(w http.ResponseWriter, r *http.Request) error {
	var in PublishInput
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	t, err := h.svc.Publish(r.Context(), caller(r).UserID, in)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, t)
}

func (h *Handler) driverTrips(w http.ResponseWriter, r *http.Request) error {
	ts, err := h.svc.DriverTrips(r.Context(), caller(r).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"trips": ts})
}

func (h *Handler) requests(w http.ResponseWriter, r *http.Request) error {
	rs, err := h.svc.TripRequests(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"bookings": rs})
}

func (h *Handler) approve(w http.ResponseWriter, r *http.Request) error {
	b, err := h.svc.Approve(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

func (h *Handler) decline(w http.ResponseWriter, r *http.Request) error {
	b, err := h.svc.Decline(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

func (h *Handler) board(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Code string `json:"code"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	b, err := h.svc.Board(r.Context(), caller(r).UserID, r.PathValue("id"), in.Code)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

func (h *Handler) noShow(w http.ResponseWriter, r *http.Request) error {
	b, err := h.svc.NoShow(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

// tripAction adapts Start and Complete, which share one signature.
func (h *Handler) tripAction(fn func(ctx context.Context, driverID, tripID string) (Trip, error)) httpx.Handler {
	return func(w http.ResponseWriter, r *http.Request) error {
		t, err := fn(r.Context(), caller(r).UserID, r.PathValue("id"))
		if err != nil {
			return err
		}
		return httpx.JSON(w, http.StatusOK, t)
	}
}

func (h *Handler) cancelTrip(w http.ResponseWriter, r *http.Request) error {
	reason, err := decodeReason(r)
	if err != nil {
		return err
	}
	t, err := h.svc.CancelTrip(r.Context(), caller(r).UserID, r.PathValue("id"), reason)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, t)
}

func (h *Handler) adminTrips(w http.ResponseWriter, r *http.Request) error {
	q, err := listing.Read(r, "status")
	if err != nil {
		return err
	}
	ts, next, err := h.svc.AdminTrips(r.Context(), q)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"trips": ts, "next": next})
}

func (h *Handler) adminCancelTrip(w http.ResponseWriter, r *http.Request) error {
	reason, err := decodeReason(r)
	if err != nil {
		return err
	}
	t, err := h.svc.AdminCancelTrip(r.Context(), caller(r).UserID, r.PathValue("id"), reason)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, t)
}

func (h *Handler) adminCancelBooking(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Reason     string `json:"reason"`
		RefundKobo *int64 `json:"refund_kobo"`
	}
	if r.ContentLength != 0 {
		if err := httpx.Decode(r, &in); err != nil {
			return err
		}
	}
	reason, err := restrict.CleanReason(in.Reason)
	if err != nil {
		return err
	}
	b, err := h.svc.AdminCancelBooking(r.Context(), caller(r).UserID, r.PathValue("id"), reason, in.RefundKobo)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}

func (h *Handler) adminTripBookings(w http.ResponseWriter, r *http.Request) error {
	bs, err := h.svc.AdminTripBookings(r.Context(), r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"bookings": bs})
}

func (h *Handler) adminRefundNoShowFee(w http.ResponseWriter, r *http.Request) error {
	b, err := h.svc.AdminRefundNoShowFee(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, b)
}
