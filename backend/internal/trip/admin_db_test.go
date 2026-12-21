package trip

import (
	"context"
	"errors"
	"net/http"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

func exec(t *testing.T, pool *pgxpool.Pool, sql string, args ...any) {
	t.Helper()
	if _, err := pool.Exec(context.Background(), sql, args...); err != nil {
		t.Fatal(err)
	}
}

func TestARestrictedDriversTripTakesNobodyNew(t *testing.T) {
	for kind, sql := range map[string][3]string{
		"suspended": {`UPDATE drivers SET status = 'suspended' WHERE user_id = $1`, `UPDATE drivers SET status = 'approved' WHERE user_id = $1`, "driver_suspended"},
		"blocked": {`INSERT INTO restrictions (user_id, kind, reason) VALUES ($1, 'block', 'Fight')`,
			`UPDATE restrictions SET lifted_at = now() WHERE user_id = $1`, "blocked"},
	} {
		t.Run(kind, func(t *testing.T) {
			s, pool, _ := setupWith(t, bendRouter{})
			ctx := context.Background()
			dep := time.Now().Add(3 * time.Hour)
			manual, driver := dbtest.Trip(t, pool, "published", dep)
			auto, autoDriver := dbtest.Trip(t, pool, "published", dep)
			exec(t, pool, `UPDATE trips SET approval = 'auto' WHERE id = $1`, auto)
			waiting := dbtest.AddBooking(t, pool, manual, "pending")
			unpaid := dbtest.AddBooking(t, pool, manual, "approved")
			_, account := dbtest.AddPayment(t, pool, unpaid, "awaiting")
			seated := paid(t, pool, manual)

			found := func() int {
				t.Helper()
				res, err := s.Search(ctx, SearchQuery{FromCity: "Lokoja", ToCity: "Lokoja", Date: dep.In(lagos).Format(time.DateOnly), SearchRadiusKm: 25,
					FromLat: ptr(7.8023), FromLng: ptr(6.7429), ToLat: ptr(7.7820), ToLng: ptr(6.7230)})
				if err != nil {
					t.Fatal(err)
				}
				near, err := s.Nearby(ctx, seated.PassengerID, NearbyQuery{Lat: 7.8023, Lng: 6.7429})
				if err != nil {
					t.Fatal(err)
				}
				if len(res) != len(near) {
					t.Fatalf("search finds %d and nearby %d", len(res), len(near))
				}
				return len(res)
			}
			request := func(trip string) error {
				_, err := s.Request(ctx, dbtest.User(t, pool, "New Rider"), trip, RequestInput{BoardM: 0, AlightM: 1000})
				return err
			}
			if n := found(); n != 2 {
				t.Fatalf("%d trips before, want 2", n)
			}

			for _, d := range []string{driver, autoDriver} {
				exec(t, pool, sql[0], d)
			}
			if n := found(); n != 0 {
				t.Fatalf("%d trips still listed", n)
			}
			for _, trip := range []string{manual, auto} {
				if err := request(trip); code(err) != "driver_unavailable" {
					t.Fatalf("new request: %v", err)
				}
			}
			// The check inside the booking's own transaction, for a restriction that lands midway.
			if _, err := s.requestApproved(ctx, dbtest.User(t, pool, "Quick Rider"), auto, RequestInput{BoardM: 0, AlightM: 1000, Seats: 1}); code(err) != "driver_unavailable" {
				t.Fatalf("auto approval: %v", err)
			}
			if _, err := s.Approve(ctx, driver, waiting.ID); code(err) != sql[2] {
				t.Fatalf("approving a request: %v", err)
			}
			if got := bookingStatus(t, pool, waiting.ID); got != "pending" {
				t.Fatalf("the request is %s", got)
			}

			// Seats people already hold carry on, payment included.
			if _, _, err := s.Pay(ctx, unpaid.PassengerID, unpaid.ID); err != nil {
				t.Fatalf("paying for a held seat: %v", err)
			}
			if err := s.money.Deposit(ctx, payment.Deposit{AccountNumber: account, AmountKobo: unpaid.AmountKobo, TxnID: "t1"}); err != nil {
				t.Fatal(err)
			}
			for _, b := range []dbtest.Booking{unpaid, seated} {
				if got := bookingStatus(t, pool, b.ID); got != "confirmed" {
					t.Fatalf("held seat is %s", got)
				}
			}

			for _, d := range []string{driver, autoDriver} {
				exec(t, pool, sql[1], d)
			}
			if n := found(); n != 2 {
				t.Fatalf("%d trips after lifting it, want 2", n)
			}
			if err := request(auto); err != nil {
				t.Fatalf("booking after lifting it: %v", err)
			}
			if _, err := s.Approve(ctx, driver, waiting.ID); err != nil {
				t.Fatalf("approving after lifting it: %v", err)
			}
		})
	}
}

func ptr[T any](v T) *T { return &v }

func TestAdminCancelsOneBooking(t *testing.T) {
	s, pool, ev := setup(t)
	// Even with late rules, a cancellation by us gives everything back.
	s.cfg.Rates.LateCancel = []pricing.CancelStep{{Within: 48 * time.Hour, RefundPct: 0}}
	ctx := context.Background()
	ada := dbtest.User(t, pool, "Ada Admin")
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-10*time.Minute))
	leaves, stays := paid(t, pool, tripID), paid(t, pool, tripID)
	exec(t, pool, `UPDATE bookings SET boarded_at = now() WHERE id = $1`, stays.ID)
	s.track.begin(driver, tripID, []string{leaves.PassengerID, stays.PassengerID})

	views, err := s.AdminTripBookings(ctx, tripID)
	if err != nil || len(views) != 2 || views[0].AdminRefundKobo == nil || *views[0].AdminRefundKobo != leaves.AmountKobo {
		t.Fatalf("bookings = %+v, %v", views, err)
	}

	// The admin saw another amount: nothing happens.
	if _, err := s.AdminCancelBooking(ctx, ada, leaves.ID, "Fell ill", ptr(int64(0))); code(err) != "refund_changed" {
		t.Fatalf("with an old amount: %v", err)
	}
	if got := bookingStatus(t, pool, leaves.ID); got != "confirmed" || transferTo(t, pool, leaves.PassengerID, "refund") != 0 {
		t.Fatalf("something moved although it was refused: %s", got)
	}

	b, err := s.AdminCancelBooking(ctx, ada, leaves.ID, "Fell ill", ptr(leaves.AmountKobo))
	if err != nil {
		t.Fatal(err)
	}
	if b.Status != Cancelled || b.BoardingCode != "" || b.CancelReason == nil || *b.CancelReason != "Fell ill" {
		t.Fatalf("booking = %+v", b)
	}
	if got := transferTo(t, pool, leaves.PassengerID, "refund"); got != leaves.AmountKobo {
		t.Fatalf("refund = %d, want the full fare", got)
	}
	if st := dbtest.One[string](t, pool, `SELECT status FROM transfers WHERE user_id = $1`, leaves.PassengerID); st != "ready" {
		t.Fatalf("the refund is %s: it has to wait for a withdrawal", st)
	}
	if !ev.got(leaves.PassengerID, "booking.cancelled") || !ev.got(driver, "booking.cancelled") || ev.got(stays.PassengerID, "booking.cancelled") {
		t.Fatal("the passenger and the driver should be told, and nobody else")
	}
	s.DriverLocation(ctx, driver, 7.8, 6.7)
	if ev.got(leaves.PassengerID, "trip.location") || !ev.got(stays.PassengerID, "trip.location") {
		t.Fatal("only people still on the trip follow the car")
	}
	if _, err := s.AdminCancelBooking(ctx, ada, leaves.ID, "Again", nil); httpStatus(err) != http.StatusConflict {
		t.Fatalf("twice: %v, want a 409", err)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*)::int FROM activity WHERE booking_id = $1 AND action = 'booking.cancelled'
		AND admin_id = $2 AND person_id = $3 AND amount_kobo = $4 AND reason = 'Fell ill' AND about @> ARRAY[$5::uuid]`,
		leaves.ID, ada, leaves.PassengerID, leaves.AmountKobo, driver); n != 1 {
		t.Fatalf("%d log entries, want 1", n)
	}

	// The driver is paid for the one who stayed only, and nobody is refunded twice.
	if _, err := s.Complete(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}
	if got := transferTo(t, pool, driver, "payout"); got != 85000 {
		t.Fatalf("payout = %d, want 85000", got)
	}
	if got := transferTo(t, pool, leaves.PassengerID, "refund"); got != leaves.AmountKobo {
		t.Fatalf("refund after the trip = %d", got)
	}
	if _, err := s.AdminCancelBooking(ctx, ada, stays.ID, "Too late", nil); httpStatus(err) != http.StatusConflict {
		t.Fatalf("after the trip: %v, want a 409", err)
	}
}

func TestAdminCancelsABookingBeforeItIsPaid(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	ada := dbtest.User(t, pool, "Ada Admin")
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	asked, held := dbtest.AddBooking(t, pool, tripID, "pending"), dbtest.AddBooking(t, pool, tripID, "approved")
	id, _ := dbtest.AddPayment(t, pool, held, "awaiting")
	exec(t, pool, `UPDATE payments SET received_kobo = 40000, tsq_kobo = 40000 WHERE id = $1`, id)
	for b, want := range map[dbtest.Booking]int64{asked: 0, held: 40000} {
		if _, err := s.AdminCancelBooking(ctx, ada, b.ID, "Asked by phone", &want); err != nil {
			t.Fatal(err)
		}
		if got := bookingStatus(t, pool, b.ID); got != "cancelled" {
			t.Fatalf("booking is %s", got)
		}
	}
	if left := dbtest.One[int](t, pool, `SELECT count(*)::int FROM transfers`); left != 0 {
		t.Fatal("a part payment goes back when its account closes, not here: that would refund it twice")
	}
}

func TestAdminTripListGoesAllTheWayBack(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	first, driver := dbtest.Trip(t, pool, "published", time.Now().Add(time.Hour))
	exec(t, pool, `UPDATE users SET full_name = 'Musa Bello' WHERE id = $1`, driver)
	// Many leave at the same moment, so the order can't rest on the time alone.
	exec(t, pool, `INSERT INTO trips (driver_id, status, departure_at, seats_total, contribution_kobo, total_distance_m)
		SELECT driver_id, 'completed', now() - (n / 40) * interval '1 day', 4, 100000, 10000 FROM trips, generate_series(1, 120) n WHERE id = $1`, first)
	walk := func(q listing.Query) []AdminTrip {
		t.Helper()
		var all []AdminTrip
		seen := map[string]bool{}
		for {
			page, next, err := s.AdminTrips(ctx, q)
			if err != nil {
				t.Fatal(err)
			}
			for _, trip := range page {
				if seen[trip.ID] {
					t.Fatal("the same trip twice")
				}
				seen[trip.ID] = true
			}
			all = append(all, page...)
			if next == nil {
				return all
			}
			q.After = cursor(t, *next, page[len(page)-1])
		}
	}
	if n := len(walk(listing.Query{})); n != 121 {
		t.Fatalf("%d trips, want all 121", n)
	}
	if n := len(walk(listing.Query{Filter: "completed", Q: "musa"})); n != 120 {
		t.Fatalf("%d completed trips by Musa, want 120", n)
	}
	for q, want := range map[string]int{"ganaja": 1, "KJA-482": 121, "nobody": 0, "%": 0} {
		if n := len(walk(listing.Query{Q: q})); n != want {
			t.Errorf("%q finds %d trips, want %d", q, n, want)
		}
	}
	soon, _ := dbtest.Trip(t, pool, "published", time.Now().Add(30*time.Minute))
	if up := walk(listing.Query{Filter: "published"}); len(up) != 2 || up[0].ID != soon {
		t.Fatal("the next trip to leave should be on top")
	}
}

// cursor checks that next points at the last row, and returns it.
func cursor(t *testing.T, next string, last AdminTrip) listing.Cursor {
	t.Helper()
	c := listing.Cursor{At: last.DepartureAt, ID: last.ID}
	if c.String() != next {
		t.Fatalf("next = %s, want %s", next, c)
	}
	return c
}

func code(err error) string {
	var he *httpx.Error
	if errors.As(err, &he) {
		return he.Code
	}
	return ""
}
