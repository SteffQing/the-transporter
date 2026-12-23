package trip

import (
	"context"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/rules"
)

// saveRules adds a version of the rules, as the admin site does, and returns its id.
func saveRules(t *testing.T, pool *pgxpool.Pool, commission, noShow int64, steps ...rules.Step) int64 {
	t.Helper()
	ctx := context.Background()
	tx, err := pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	r := rules.Rule{CommissionPct: commission, NoShowRefundPct: noShow, LateCancel: steps}
	if err := r.Check(); err != nil {
		t.Fatal(err)
	}
	saved, err := rules.Insert(ctx, tx, r, nil)
	if err != nil {
		t.Fatal(err)
	}
	if err := tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	return saved.ID
}

func TestANewBookingTakesTheRulesThatAreCurrent(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(3*time.Hour))
	rulesOf := func(id string) *int64 {
		return dbtest.One[*int64](t, pool, `SELECT rules_id FROM bookings WHERE id = $1`, id)
	}

	// Before any rules are saved a booking has none, and the .env ones apply.
	first, err := s.Request(ctx, dbtest.User(t, pool, "First Rider"), tripID, RequestInput{BoardM: 0, AlightM: 1000})
	if err != nil {
		t.Fatal(err)
	}
	if got := rulesOf(first.ID); got != nil {
		t.Fatalf("a booking made with no saved rules has rules %d", *got)
	}

	v1 := saveRules(t, pool, 10, 50)
	b1, err := s.Request(ctx, dbtest.User(t, pool, "Second Rider"), tripID, RequestInput{BoardM: 0, AlightM: 1000})
	if err != nil {
		t.Fatal(err)
	}
	v2 := saveRules(t, pool, 30, 0)
	b2, err := s.Request(ctx, dbtest.User(t, pool, "Third Rider"), tripID, RequestInput{BoardM: 0, AlightM: 1000})
	if err != nil {
		t.Fatal(err)
	}
	if got := rulesOf(b1.ID); got == nil || *got != v1 {
		t.Fatalf("booking before the change has rules %v, want %d", got, v1)
	}
	if got := rulesOf(b2.ID); got == nil || *got != v2 {
		t.Fatalf("booking after the change has rules %v, want %d", got, v2)
	}
}

// Bookings made under older rules are split by those rules, whatever is
// current when they are cancelled, shown in the app or paid out.
func TestABookingKeepsTheRulesItWasMadeUnder(t *testing.T) {
	s, pool, _ := setup(t) // the .env rules: 15% commission, no late-cancel steps
	ctx := context.Background()
	v1 := saveRules(t, pool, 10, 50, rules.Step{WithinMinutes: 24 * 60, RefundPct: 75})
	v2 := saveRules(t, pool, 30, 0, rules.Step{WithinMinutes: 24 * 60, RefundPct: 0})

	tripID, driver := dbtest.Trip(t, pool, "published", time.Now().Add(time.Hour))
	made := func(rulesID int64) dbtest.Booking {
		b := paid(t, pool, tripID)
		exec(t, pool, `UPDATE bookings SET rules_id = $2 WHERE id = $1`, b.ID, rulesID)
		return b
	}
	rideOld, rideNew := made(v1), made(v2)
	cancelOld, cancelNew := made(v1), made(v2)
	missOld, missNew := made(v1), made(v2)
	as := func(id string) httpx.Identity { return httpx.Identity{UserID: id, Role: "rider"} }

	// What the app shows is the rule the booking was made under.
	for _, c := range []struct {
		b      dbtest.Booking
		refund int64
		pct    int64
	}{{cancelOld, 75000, 75}, {cancelNew, 0, 0}} {
		v, err := s.BookingDetail(ctx, as(c.b.PassengerID), c.b.ID)
		if err != nil || v.CancelRefundKobo == nil || *v.CancelRefundKobo != c.refund || len(v.LateCancel) != 1 || v.LateCancel[0].RefundPct != c.pct {
			t.Fatalf("view of a booking made under the rules with %d%% back: refund %v, rules %v, %v", c.pct, v.CancelRefundKobo, v.LateCancel, err)
		}
		// Cancelling for what the app showed goes through, and gives back exactly that.
		if _, err := s.CancelBooking(ctx, as(c.b.PassengerID), c.b.ID, "", v.CancelRefundKobo); err != nil {
			t.Fatal(err)
		}
		if got := transferTo(t, pool, c.b.PassengerID, "refund"); got != c.refund {
			t.Fatalf("refund = %d, want %d", got, c.refund)
		}
	}

	if _, err := s.Start(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}
	for _, b := range []dbtest.Booking{rideOld, rideNew} {
		if _, err := s.Board(ctx, driver, b.ID, b.Code); err != nil {
			t.Fatal(err)
		}
	}
	exec(t, pool, `UPDATE bookings SET no_show_at = now() WHERE id = ANY($1)`, []string{missOld.ID, missNew.ID})
	if _, err := s.Complete(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}

	// The no-show refund follows the booking's rules too: half, and none.
	if got := transferTo(t, pool, missOld.PassengerID, "refund"); got != 50000 {
		t.Fatalf("no-show refund under the old rules = %d, want half", got)
	}
	if got := transferTo(t, pool, missNew.PassengerID, "refund"); got != 0 {
		t.Fatalf("no-show refund under the new rules = %d, want none", got)
	}
	// Each booking's money is shared at its own commission: 10% on the old
	// ones, 30% on the new ones.
	want := int64(90000 + // a full fare, old rules
		70000 + // a full fare, new rules
		22500 + // the fee for cancelling late (25,000), old rules
		70000 + // the fee for cancelling late (all 100,000), new rules
		45000 + // the half of a no-show fare kept (50,000), old rules
		70000) // all of a no-show fare kept, new rules
	if got := transferTo(t, pool, driver, "payout"); got != want {
		t.Fatalf("payout = %d, want %d", got, want)
	}
}
