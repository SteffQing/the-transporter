package admin

import (
	"context"
	"net/http"
	"strconv"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
)

// Activity is one line of the log: who did what to whom, when and why.
type Activity struct {
	ID         int64     `json:"id"`
	At         time.Time `json:"at"`
	AdminID    string    `json:"admin_id"`
	AdminName  string    `json:"admin_name"`
	Action     string    `json:"action"` // see internal/activity
	PersonID   *string   `json:"person_id"`
	PersonName *string   `json:"person_name"`
	TripID     *string   `json:"trip_id"`
	BookingID  *string   `json:"booking_id"`
	Route      *string   `json:"route"` // of the booking, or else the trip
	AmountKobo *int64    `json:"amount_kobo"`
	Detail     string    `json:"detail"`
	Reason     string    `json:"reason"` // left out once the person closed their account
}

// activity lists the log, latest first: all of it, or what concerns one person.
func (s *store) activity(ctx context.Context, personID string, q listing.Query, limit int) ([]Activity, error) {
	return list[Activity](ctx, s.pool, `SELECT a.id, a.at, a.admin_id::text, COALESCE(NULLIF(adm.full_name, ''), adm.email::text), a.action,
			a.person_id::text, COALESCE(NULLIF(p.full_name, ''), p.email::text), a.trip_id::text, a.booking_id::text,
			COALESCE((SELECT b.board_name || ' to ' || b.alight_name FROM bookings b WHERE b.id = a.booking_id),
				(SELECT string_agg(ts.name, ' to ' ORDER BY ts.seq) FROM trip_stops ts WHERE ts.trip_id = a.trip_id)),
			a.amount_kobo, a.detail, CASE WHEN p.deleted_at IS NULL THEN a.reason ELSE '' END
		FROM activity a JOIN users adm ON adm.id = a.admin_id LEFT JOIN users p ON p.id = a.person_id
		WHERE ($1 = '' OR a.about @> ARRAY[NULLIF($1, '')::uuid])
			AND ($2 = '' OR adm.full_name ILIKE '%' || $2 || '%' OR adm.email::text ILIKE '%' || $2 || '%'
				OR p.full_name ILIKE '%' || $2 || '%' OR p.email::text ILIKE '%' || $2 || '%'
				OR (a.reason ILIKE '%' || $2 || '%' AND p.deleted_at IS NULL))
			AND ($3 = '' OR a.id < NULLIF($3, '')::bigint)
		ORDER BY a.id DESC LIMIT $4`, personID, listing.Escape(q.Q), q.After.ID, limit)
}

func (h *Handler) activity(w http.ResponseWriter, r *http.Request) error {
	q, err := listing.Read(r, "")
	if err != nil {
		return err
	}
	as, err := h.store.activity(r.Context(), "", q, listing.PageSize+1)
	if err != nil {
		return err
	}
	as, next := listing.Cut(as, func(a Activity) listing.Cursor { return listing.Cursor{At: a.At, ID: strconv.FormatInt(a.ID, 10)} })
	return httpx.JSON(w, http.StatusOK, map[string]any{"activity": as, "next": next})
}
