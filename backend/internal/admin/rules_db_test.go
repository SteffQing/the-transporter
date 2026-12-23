package admin_test

import (
	"context"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/rules"
)

type rulesPage struct {
	Current *rules.Rule
	History []rules.Rule
}

func TestRulesAreChangedFromTheSite(t *testing.T) {
	s := newSite(t)
	ctx := context.Background()
	ada, sam := s.person("Ada Admin", "admin"), s.person("Sam Super", "super_admin")
	count := func(table string) int { return dbtest.One[int](t, s.pool, `SELECT count(*) FROM `+table) }
	get := func(who, role string) rulesPage {
		w := s.as(who, role, "GET", "/v1/admin/rules", "")
		s.want(w, 200, "read the rules")
		return read[rulesPage](t, w)
	}

	// The server starts with the .env values as the first rules, and the
	// bookings that exist take them.
	tripID, _ := dbtest.Trip(t, s.pool, "published", time.Now().Add(24*time.Hour))
	old := dbtest.AddBooking(t, s.pool, tripID, "confirmed")
	env := pricing.Rates{CommissionPct: 15, NoShowRefundPct: 50, LateCancel: []pricing.CancelStep{{Within: 24 * time.Hour, RefundPct: 75}}}
	for range 2 { // and starting again changes nothing
		if err := rules.Seed(ctx, s.pool, env); err != nil {
			t.Fatal(err)
		}
	}
	if n := count("fare_rules"); n != 1 {
		t.Fatalf("%d versions after seeding twice, want 1", n)
	}
	first := dbtest.One[int64](t, s.pool, `SELECT id FROM fare_rules`)
	oldRules := func() int64 {
		return dbtest.One[int64](t, s.pool, `SELECT rules_id FROM bookings WHERE id = $1`, old.ID)
	}
	if oldRules() != first {
		t.Fatalf("an existing booking has rules %d, want the first, %d", oldRules(), first)
	}

	// Any admin reads them.
	for who, role := range map[string]string{ada: "admin", sam: "super_admin"} {
		page := get(who, role)
		if page.Current == nil || page.Current.ID != first || page.Current.CommissionPct != 15 || page.Current.NoShowRefundPct != 50 ||
			len(page.Current.LateCancel) != 1 || page.Current.LateCancel[0] != (rules.Step{WithinMinutes: 1440, RefundPct: 75}) ||
			page.Current.CreatedBy != nil || len(page.History) != 1 {
			t.Fatalf("rules = %+v, %d versions", page.Current, len(page.History))
		}
	}

	const good = `{"commission_pct":20,"no_show_refund_pct":25,"late_cancel":[{"within_minutes":1440,"refund_pct":90},{"within_minutes":120,"refund_pct":40}]}`
	post := func(who, role, body string) *httptest.ResponseRecorder {
		return s.as(who, role, "POST", "/v1/admin/rules", body)
	}

	// An admin who isn't a super admin can't, even with a token that says so.
	s.want(post(ada, "super_admin", good), 403, "an admin saving rules")
	if count("fare_rules") != 1 {
		t.Fatal("an admin saved rules")
	}

	// Nonsense is refused and nothing is saved.
	for name, body := range map[string]string{
		"commission over 50":      `{"commission_pct":51,"no_show_refund_pct":25,"late_cancel":[]}`,
		"commission below 0":      `{"commission_pct":-1,"no_show_refund_pct":25,"late_cancel":[]}`,
		"no-show refund over 100": `{"commission_pct":20,"no_show_refund_pct":101,"late_cancel":[]}`,
		"refund over 100":         `{"commission_pct":20,"no_show_refund_pct":25,"late_cancel":[{"within_minutes":60,"refund_pct":101}]}`,
		"no time":                 `{"commission_pct":20,"no_show_refund_pct":25,"late_cancel":[{"within_minutes":0,"refund_pct":50}]}`,
		"same time twice":         `{"commission_pct":20,"no_show_refund_pct":25,"late_cancel":[{"within_minutes":60,"refund_pct":50},{"within_minutes":60,"refund_pct":60}]}`,
		"earlier gives less":      `{"commission_pct":20,"no_show_refund_pct":25,"late_cancel":[{"within_minutes":60,"refund_pct":80},{"within_minutes":1440,"refund_pct":30}]}`,
		"not json":                `commission`,
		"nothing":                 ``,
	} {
		s.want(post(sam, "super_admin", body), 400, name)
	}
	if count("fare_rules") != 1 || count("activity") != 0 {
		t.Fatalf("a refused save left %d versions and %d log entries", count("fare_rules"), count("activity"))
	}

	// A super admin saves; the steps are kept shortest notice first.
	w := post(sam, "admin", good) // the token is old, the database says super admin
	s.want(w, 201, "saving rules")
	saved := read[rules.Rule](t, w)
	if saved.ID <= first || saved.CommissionPct != 20 || saved.NoShowRefundPct != 25 || len(saved.LateCancel) != 2 || saved.LateCancel[0].WithinMinutes != 120 {
		t.Fatalf("saved = %+v", saved)
	}
	page := get(ada, "admin")
	if page.Current == nil || page.Current.ID != saved.ID || len(page.History) != 2 || page.History[1].ID != first ||
		page.Current.CreatedBy == nil || *page.Current.CreatedBy != sam || page.Current.CreatedByName != "Sam Super" {
		t.Fatalf("after saving: %+v, %d versions", page.Current, len(page.History))
	}
	s.want(post(sam, "super_admin", good), 409, "the same rules again")

	// One log entry, written with the change.
	if n := dbtest.One[int](t, s.pool, `SELECT count(*) FROM activity WHERE action = 'rules.changed' AND admin_id = $1 AND detail LIKE '%commission 20%'`, sam); n != 1 {
		t.Fatalf("%d log entries for the change, want 1", n)
	}

	// The change reaches new bookings only, and no version can be changed.
	if oldRules() != first {
		t.Fatalf("an existing booking moved to rules %d", oldRules())
	}
	if _, err := s.pool.Exec(ctx, `UPDATE fare_rules SET commission_pct = 1`); err == nil {
		t.Fatal("a saved version was changed")
	}
	if _, err := s.pool.Exec(ctx, `DELETE FROM fare_rules`); err == nil {
		t.Fatal("a saved version was deleted")
	}
}

// Our cut on the overview adds up each booking at the commission it was made under.
func TestTheOverviewCutUsesEachBookingsOwnCommission(t *testing.T) {
	s := newSite(t)
	sam := s.person("Sam Super", "super_admin")
	ctx := context.Background()
	if err := rules.Seed(ctx, s.pool, pricing.Rates{CommissionPct: 10}); err != nil {
		t.Fatal(err)
	}
	first := dbtest.One[int64](t, s.pool, `SELECT id FROM fare_rules`)
	second := dbtest.One[int64](t, s.pool, `INSERT INTO fare_rules (commission_pct, no_show_refund_pct) VALUES (30, 50) RETURNING id`)

	tripID, _ := dbtest.Trip(t, s.pool, "completed", time.Now().Add(-24*time.Hour))
	for _, rulesID := range []int64{first, second} {
		b := dbtest.AddBooking(t, s.pool, tripID, "completed")
		s.exec(`UPDATE bookings SET ended_at = now(), rules_id = $2 WHERE id = $1`, b.ID, rulesID)
	}
	// One more from before rules were kept: the handler's 15% applies.
	b := dbtest.AddBooking(t, s.pool, tripID, "completed")
	s.exec(`UPDATE bookings SET ended_at = now() WHERE id = $1`, b.ID)

	w := s.as(sam, "super_admin", "GET", "/v1/admin/overview", "")
	s.want(w, 200, "overview")
	type cut struct {
		Money struct {
			Commission7d  int64 `json:"commission_7d_kobo"`
			Commission30d int64 `json:"commission_30d_kobo"`
		} `json:"money"`
	}
	m := read[cut](t, w)
	if want := int64(10000 + 30000 + 15000); m.Money.Commission7d != want || m.Money.Commission30d != want {
		t.Fatalf("our cut = %d (7 days) and %d (30 days), want %d", m.Money.Commission7d, m.Money.Commission30d, want)
	}
}
