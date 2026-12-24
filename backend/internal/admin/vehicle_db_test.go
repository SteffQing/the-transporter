package admin_test

import (
	"net/http"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

// A driver has one vehicle. It is never edited: they delete it and apply
// again with the new one. With none, they can't publish.
func TestADriverDeletesTheirVehicleAndAddsItAgain(t *testing.T) {
	s := newSite(t)
	dan := s.person("Dan Driver", "rider")
	s.want(s.as(dan, "rider", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "applying")
	plate := func() string {
		return dbtest.One[string](t, s.pool, `SELECT plate_number FROM drivers WHERE user_id = $1`, dan)
	}
	if plate() != "ABC 123 XY" {
		t.Fatalf("after applying, plate %q", plate())
	}

	s.want(s.as(dan, "driver", "DELETE", "/v1/driver/vehicle", ""), http.StatusNoContent, "deleting the vehicle")
	if plate() != "" {
		t.Fatalf("after deleting, plate %q", plate())
	}
	if _, err := s.gate.VehicleSeats(t.Context(), dan); err == nil {
		t.Fatal("a driver with no vehicle should not get seats to publish with")
	}
	s.want(s.as(dan, "driver", "DELETE", "/v1/driver/vehicle", ""), http.StatusNotFound, "deleting it twice")
	// Still a driver: deleting the car doesn't end that.
	if role := dbtest.One[string](t, s.pool, `SELECT role FROM users WHERE id = $1`, dan); role != "driver" {
		t.Fatalf("role after deleting the vehicle: %s", role)
	}

	s.want(s.as(dan, "driver", "POST", "/v1/driver/apply", `{"vehicle_make":"Honda","vehicle_model":"Pilot","plate_number":"lag 777 aa","seats":6}`), http.StatusAccepted, "adding the new one")
	if plate() != "LAG 777 AA" {
		t.Fatalf("after adding again, plate %q", plate())
	}
	if seats, err := s.gate.VehicleSeats(t.Context(), dan); err != nil || seats != 6 {
		t.Fatalf("seats after adding again: %d, %v", seats, err)
	}
}

func TestOnlyADriverCanDeleteAVehicle(t *testing.T) {
	s := newSite(t)
	ria := s.person("Ria Rider", "rider")
	s.want(s.as(ria, "rider", "DELETE", "/v1/driver/vehicle", ""), http.StatusForbidden, "a rider deleting a vehicle")
}

// Vehicle papers belong to the vehicle: deleting it withdraws them, keeps the
// history, and the new vehicle needs its own papers before publishing.
func TestDeletingTheVehicleWithdrawsItsPapers(t *testing.T) {
	s := newSite(t)
	dan := s.person("Dan Driver", "rider")
	s.want(s.as(dan, "rider", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "applying")
	s.exec(`UPDATE drivers SET vehicle_verified_at = now() WHERE user_id = $1`, dan)
	s.exec(`INSERT INTO checks (user_id, kind, status, details, files) VALUES ($1, 'vehicle', 'approved', '{"plate_number":"ABC 123 XY"}', '{photo_front.jpg}')`, dan)
	// Another driver's papers are not touched.
	eve := s.person("Eve Driver", "rider")
	s.want(s.as(eve, "rider", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "eve applies")
	s.exec(`INSERT INTO checks (user_id, kind, status) VALUES ($1, 'vehicle', 'approved')`, eve)

	s.want(s.as(dan, "driver", "DELETE", "/v1/driver/vehicle", ""), http.StatusNoContent, "deleting the vehicle")

	if dbtest.One[bool](t, s.pool, `SELECT vehicle_verified_at IS NOT NULL FROM drivers WHERE user_id = $1`, dan) {
		t.Fatal("the deleted vehicle should no longer count as verified")
	}
	if got := dbtest.One[string](t, s.pool, `SELECT status || ':' || cardinality(files) FROM checks WHERE user_id = $1`, dan); got != "withdrawn:0" {
		t.Fatalf("dan's vehicle check: %s, want withdrawn with no files", got)
	}
	if got := dbtest.One[string](t, s.pool, `SELECT status FROM checks WHERE user_id = $1`, eve); got != "approved" {
		t.Fatalf("eve's check changed to %s", got)
	}
	// The app sees it as papers to send again.
	checks := read[struct {
		Checks []struct{ Kind, Status string } `json:"checks"`
	}](t, s.as(dan, "driver", "GET", "/v1/verification", ""))
	if len(checks.Checks) != 1 || checks.Checks[0].Status != "withdrawn" {
		t.Fatalf("GET /v1/verification: %+v", checks)
	}
}
