package admin

import (
	"context"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

// ---------- search ----------

type Found struct {
	ID           string  `json:"id"`
	FullName     string  `json:"full_name"`
	Email        string  `json:"email"`
	Phone        *string `json:"phone"`
	Role         string  `json:"role"`
	DriverStatus *string `json:"driver_status"`
	PlateNumber  string  `json:"plate_number"`
	Blocked      bool    `json:"blocked"`
}

const minSearch = 3

func (s *store) search(ctx context.Context, q string) ([]Found, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT u.id::text, u.full_name, u.email::text, u.phone, COALESCE(u.admin_role, u.role), d.status, COALESCE(d.plate_number, ''),
			EXISTS (SELECT 1 FROM restrictions r WHERE r.user_id = u.id AND r.kind = 'block' AND r.lifted_at IS NULL)
		FROM users u LEFT JOIN drivers d ON d.user_id = u.id
		WHERE u.deleted_at IS NULL AND `+listing.Person+`
		ORDER BY (u.full_name ILIKE $1::text || '%') DESC, u.full_name, u.created_at LIMIT 20`, listing.Escape(q), listing.Phone(q), listing.Plate(q))
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, pgx.RowToStructByPos[Found])
}

// search is a POST so that names and phone numbers stay out of URLs and logs.
func (h *Handler) search(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Q string `json:"q"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	in.Q = strings.TrimSpace(in.Q)
	if n := len([]rune(in.Q)); n < minSearch || n > 100 {
		return httpx.BadRequest("type at least 3 characters")
	}
	found, err := h.store.search(r.Context(), in.Q)
	if err != nil {
		return err
	}
	if found == nil {
		found = []Found{}
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"people": found})
}

// ---------- one person ----------

// Person is everything the person page shows. For a closed account only ID and
// DeletedAt are filled in.
type Person struct {
	ID           string        `json:"id"`
	DeletedAt    *time.Time    `json:"deleted_at"`
	CreatedAt    time.Time     `json:"created_at"`
	Email        string        `json:"email"`
	FullName     string        `json:"full_name"`
	Phone        *string       `json:"phone"`
	Photo        *string       `json:"photo"`
	Role         string        `json:"role"`
	IDVerifiedAt *time.Time    `json:"id_verified_at"`
	Blocked      bool          `json:"blocked"`
	Driver       *PersonDriver `json:"driver"`
	Bank         *PersonBank   `json:"bank"`
	Rating       *float64      `json:"rating"` // nil until the first one
	RatingCount  int           `json:"rating_count"`
	PaidInKobo   int64         `json:"paid_in_kobo"` // what they paid for bookings
	SentKobo     int64         `json:"sent_kobo"`    // refunds and payouts that reached their bank
	OwedKobo     int64         `json:"owed_kobo"`    // theirs, not sent yet
	Restrictions []Restriction `json:"restrictions"` // latest first
	Checks       []PersonCheck `json:"checks"`       // latest first
	Trips        []PersonTrip  `json:"trips"`        // they drove; what is still to come is first
	Bookings     []PersonRide  `json:"bookings"`     // they made; live ones first
	Money        []Movement    `json:"money"`        // latest first
	Activity     []Activity    `json:"activity"`     // what admins did that concerns them, latest first
	Ratings      []Rating      `json:"ratings"`      // they got, latest first
}

type PersonDriver struct {
	Status            string     `json:"status"`
	VehicleMake       string     `json:"vehicle_make"`
	VehicleModel      string     `json:"vehicle_model"`
	VehicleColor      string     `json:"vehicle_color"`
	VehicleType       string     `json:"vehicle_type"`
	PlateNumber       string     `json:"plate_number"`
	Seats             int        `json:"seats"`
	LicenceVerifiedAt *time.Time `json:"licence_verified_at"`
	VehicleVerifiedAt *time.Time `json:"vehicle_verified_at"`
	CreatedAt         time.Time  `json:"created_at"`
}

type PersonBank struct {
	BankName      string    `json:"bank_name"`
	AccountName   string    `json:"account_name"`
	Last4         string    `json:"last4"`
	AccountNumber *string   `json:"account_number"` // super admins only
	UpdatedAt     time.Time `json:"updated_at"`
}

type Restriction struct {
	Kind      string     `json:"kind"` // block | suspension
	Reason    string     `json:"reason"`
	By        *string    `json:"by"`
	CreatedAt time.Time  `json:"created_at"`
	LiftedAt  *time.Time `json:"lifted_at"`
	LiftedBy  *string    `json:"lifted_by"`
}

type PersonCheck struct {
	ID          int64      `json:"id"`
	Kind        string     `json:"kind"`
	Status      string     `json:"status"`
	Note        string     `json:"note"`
	SubmittedAt time.Time  `json:"submitted_at"`
	ReviewedAt  *time.Time `json:"reviewed_at"`
	ReviewedBy  *string    `json:"reviewed_by"`
}

type PersonTrip struct {
	ID             string    `json:"id"`
	Route          string    `json:"route"`
	DepartureAt    time.Time `json:"departure_at"`
	Status         string    `json:"status"`
	SeatsConfirmed int       `json:"seats_confirmed"`
	SeatsTotal     int       `json:"seats_total"`
	PaidKobo       int64     `json:"paid_kobo"`
	CancelReason   *string   `json:"cancel_reason"`
}

type PersonRide struct {
	ID           string    `json:"id"`
	TripID       string    `json:"trip_id"`
	Route        string    `json:"route"`
	BoardAt      time.Time `json:"board_at"`
	Status       string    `json:"status"`
	Seats        int       `json:"seats"`
	AmountKobo   int64     `json:"amount_kobo"`
	DriverID     string    `json:"driver_id"`
	DriverName   string    `json:"driver_name"`
	CancelReason *string   `json:"cancel_reason"`
	// What they get back if an admin cancels it now; null once it can't be cancelled.
	AdminRefundKobo *int64 `json:"admin_refund_kobo"`
}

type Rating struct {
	ID        int64     `json:"id"`
	Stars     int       `json:"stars"`
	Comment   string    `json:"comment"`
	As        string    `json:"as"` // driver | passenger: what they were rated as
	FromID    string    `json:"from_id"`
	FromName  string    `json:"from_name"`
	CreatedAt time.Time `json:"created_at"`
}

func list[T any](ctx context.Context, q db.DBTX, sql string, args ...any) ([]T, error) {
	rows, err := q.Query(ctx, sql, args...)
	if err != nil {
		return nil, err
	}
	out, err := pgx.CollectRows(rows, pgx.RowToStructByPos[T])
	if out == nil {
		out = []T{}
	}
	return out, err
}

func (s *store) person(ctx context.Context, id string, fullAccount bool) (Person, error) {
	var p Person
	var deleted *time.Time
	err := s.pool.QueryRow(ctx, `SELECT id::text, deleted_at FROM users WHERE id::text = $1`, id).Scan(&p.ID, &deleted)
	if db.IsNoRows(err) {
		return p, httpx.NotFound("we can't find that person")
	}
	if err != nil {
		return p, err
	}
	if deleted != nil {
		return Person{ID: p.ID, DeletedAt: deleted, Restrictions: []Restriction{}, Checks: []PersonCheck{}, Trips: []PersonTrip{},
			Bookings: []PersonRide{}, Money: []Movement{}, Activity: []Activity{}, Ratings: []Rating{}}, nil
	}
	if err := s.pool.QueryRow(ctx, `SELECT u.created_at, u.email::text, u.full_name, u.phone, u.photo, COALESCE(u.admin_role, u.role), u.id_verified_at,
			EXISTS (SELECT 1 FROM restrictions r WHERE r.user_id = u.id AND r.kind = 'block' AND r.lifted_at IS NULL),
			(SELECT avg(stars)::float8 FROM ratings WHERE to_user = u.id), (SELECT count(*) FROM ratings WHERE to_user = u.id),
			(SELECT COALESCE(SUM(p.received_kobo), 0)::bigint FROM payments p JOIN bookings b ON b.id = p.booking_id WHERE b.passenger_id = u.id),
			(SELECT COALESCE(SUM(amount_kobo), 0)::bigint FROM transfers WHERE user_id = u.id AND status = 'sent'),
			(SELECT COALESCE(SUM(amount_kobo), 0)::bigint FROM transfers WHERE user_id = u.id AND status <> 'sent')
		FROM users u WHERE u.id = $1`, p.ID).Scan(&p.CreatedAt, &p.Email, &p.FullName, &p.Phone, &p.Photo, &p.Role, &p.IDVerifiedAt,
		&p.Blocked, &p.Rating, &p.RatingCount, &p.PaidInKobo, &p.SentKobo, &p.OwedKobo); err != nil {
		return p, err
	}
	drivers, err := list[PersonDriver](ctx, s.pool, `SELECT status, vehicle_make, vehicle_model, vehicle_color, vehicle_type, plate_number, seats,
			licence_verified_at, vehicle_verified_at, created_at FROM drivers WHERE user_id = $1`, p.ID)
	if err != nil {
		return p, err
	}
	if len(drivers) > 0 {
		p.Driver = &drivers[0]
	}
	banks, err := list[PersonBank](ctx, s.pool, `SELECT bank_name, account_name, last4, CASE WHEN $2::bool THEN account_number END, updated_at
		FROM bank_accounts WHERE user_id = $1`, p.ID, fullAccount)
	if err != nil {
		return p, err
	}
	if len(banks) > 0 {
		p.Bank = &banks[0]
	}
	if p.Restrictions, err = list[Restriction](ctx, s.pool, `SELECT r.kind, r.reason, COALESCE(NULLIF(a.full_name, ''), a.email::text), r.created_at,
			r.lifted_at, COALESCE(NULLIF(l.full_name, ''), l.email::text)
		FROM restrictions r LEFT JOIN users a ON a.id = r.made_by LEFT JOIN users l ON l.id = r.lifted_by
		WHERE r.user_id = $1 ORDER BY r.id DESC`, p.ID); err != nil {
		return p, err
	}
	if p.Checks, err = list[PersonCheck](ctx, s.pool, `SELECT c.id, c.kind, c.status, c.note, c.submitted_at, c.reviewed_at,
			COALESCE(NULLIF(a.full_name, ''), a.email::text)
		FROM checks c LEFT JOIN users a ON a.id = c.reviewed_by
		WHERE c.user_id = $1 AND c.status IN ('submitted', 'approved', 'rejected') ORDER BY c.submitted_at DESC LIMIT 50`, p.ID); err != nil {
		return p, err
	}
	if p.Trips, err = list[PersonTrip](ctx, s.pool, `SELECT t.id::text,
			COALESCE((SELECT string_agg(ts.name, ' to ' ORDER BY ts.seq) FROM trip_stops ts WHERE ts.trip_id = t.id), ''),
			t.departure_at, t.status,
			(SELECT COALESCE(SUM(b.seats), 0)::int FROM bookings b WHERE b.trip_id = t.id AND b.status IN ('confirmed', 'completed', 'no_show')),
			t.seats_total,
			(SELECT COALESCE(SUM(CASE b.status WHEN 'no_show' THEN b.no_show_fee_kobo WHEN 'cancelled' THEN b.cancel_fee_kobo ELSE b.amount_kobo END), 0)::bigint
				FROM bookings b WHERE b.trip_id = t.id AND b.status IN ('confirmed', 'completed', 'no_show', 'cancelled')),
			t.cancel_reason
		FROM trips t WHERE t.driver_id = $1
		ORDER BY (t.status IN ('published', 'in_progress')) DESC, t.departure_at DESC LIMIT 100`, p.ID); err != nil {
		return p, err
	}
	if p.Bookings, err = list[PersonRide](ctx, s.pool, `SELECT b.id::text, b.trip_id::text, b.board_name || ' to ' || b.alight_name, b.board_at,
			b.status, b.seats, b.amount_kobo, t.driver_id::text, u.full_name, b.cancel_reason,
			CASE WHEN b.status IN ('pending', 'approved', 'confirmed') AND t.status IN ('published', 'in_progress') THEN `+money.RefundIfCancelled+` END
		FROM bookings b JOIN trips t ON t.id = b.trip_id JOIN users u ON u.id = t.driver_id
		WHERE b.passenger_id = $1
		ORDER BY (b.status IN ('pending', 'approved', 'confirmed')) DESC, b.board_at DESC LIMIT 100`, p.ID); err != nil {
		return p, err
	}
	if p.Money, err = s.movements(ctx, p.ID, "", listing.Cursor{}, 100); err != nil {
		return p, err
	}
	if p.Activity, err = s.activity(ctx, p.ID, listing.Query{}, 100); err != nil {
		return p, err
	}
	p.Ratings, err = list[Rating](ctx, s.pool, `SELECT r.id, r.stars, r.comment, CASE WHEN b.passenger_id = r.to_user THEN 'passenger' ELSE 'driver' END,
			u.id::text, u.full_name, r.created_at
		FROM ratings r JOIN bookings b ON b.id = r.booking_id JOIN users u ON u.id = r.from_user
		WHERE r.to_user = $1 ORDER BY r.id DESC LIMIT 100`, p.ID)
	return p, err
}

func (h *Handler) person(w http.ResponseWriter, r *http.Request) error {
	p, err := h.store.person(r.Context(), r.PathValue("id"), httpx.Caller(r.Context()).IsSuperAdmin())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, p)
}

// ---------- blocking ----------

// block stops someone booking, publishing and becoming a driver, and their
// published trips from taking new bookings (restrict.CheckDriver). What they
// already booked stays, and so does their money: they can still withdraw it.
func (s *store) block(ctx context.Context, adminID, id, reason string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var title *string
		err := tx.QueryRow(ctx, `SELECT admin_role FROM users WHERE id::text = $1 AND deleted_at IS NULL FOR UPDATE`, id).Scan(&title)
		if db.IsNoRows(err) {
			return httpx.NotFound("we can't find that person")
		}
		if err != nil {
			return err
		}
		if title != nil {
			return httpx.Conflict("this person is an admin. A super admin has to remove them as an admin first")
		}
		if err := restrict.Add(ctx, tx, id, restrict.Block, reason, adminID); err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.PersonBlocked, PersonID: id, Reason: reason})
	})
}

func (s *store) unblock(ctx context.Context, adminID, id string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		lifted, err := restrict.Lift(ctx, tx, id, restrict.Block, adminID)
		if err != nil {
			return err
		}
		if !lifted {
			return httpx.Conflict("they aren't blocked. Reload the page")
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.PersonUnblocked, PersonID: id})
	})
}

func (h *Handler) block(w http.ResponseWriter, r *http.Request) error {
	reason, err := restrict.DecodeReason(r)
	if err != nil {
		return err
	}
	if err := h.store.block(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id"), reason); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]bool{"blocked": true})
}

func (h *Handler) unblock(w http.ResponseWriter, r *http.Request) error {
	if err := h.store.unblock(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id")); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]bool{"blocked": false})
}
