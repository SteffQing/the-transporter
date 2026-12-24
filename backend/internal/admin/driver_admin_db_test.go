package admin_test

import (
	"net/http"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

const applyBody = `{"vehicle_make":"Toyota","vehicle_model":"Sienna","vehicle_color":"Grey","plate_number":"abc 123 xy","seats":4}`

// admin and super_admin are titles for the admin site. They are not in users.role,
// so an admin can also drive.
func TestAnAdminCanAlsoBeADriver(t *testing.T) {
	s := newSite(t)
	boss := s.person("Sam Super", "super_admin")
	column := func(col string) string {
		return dbtest.One[string](t, s.pool, `SELECT COALESCE(`+col+`, '-') FROM users WHERE id = $1`, boss)
	}

	// Before applying: an admin, and a rider in the app.
	if column("role") != "rider" || column("admin_role") != "super_admin" {
		t.Fatalf("a new admin: role %s, admin_role %s", column("role"), column("admin_role"))
	}
	s.want(s.as(boss, "rider", "GET", "/v1/driver/me", ""), http.StatusForbidden, "an admin who is not a driver")
	me := read[map[string]any](t, s.as(boss, "rider", "GET", "/v1/me", ""))
	if me["role"] != "rider" || me["admin_role"] != "super_admin" || me["driver_status"] != nil {
		t.Fatalf("/v1/me before applying: %v", me)
	}

	// Applying makes them a driver and leaves the admin title alone.
	s.want(s.as(boss, "rider", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "applying as a driver")
	if column("role") != "driver" || column("admin_role") != "super_admin" {
		t.Fatalf("after applying: role %s, admin_role %s", column("role"), column("admin_role"))
	}
	me = read[map[string]any](t, s.as(boss, "driver", "GET", "/v1/me", ""))
	if me["role"] != "driver" || me["admin_role"] != "super_admin" || me["driver_status"] != "pending" {
		t.Fatalf("/v1/me after applying: %v", me)
	}

	// The refreshed token says driver, and both sides work.
	s.want(s.as(boss, "driver", "GET", "/v1/driver/me", ""), http.StatusOK, "a super admin who drives, on the driver side")
	s.want(s.as(boss, "driver", "GET", "/v1/admin/overview", ""), http.StatusOK, "a super admin who drives, on the admin side")
	s.want(s.as(boss, "driver", "GET", "/v1/admin/admins", ""), http.StatusOK, "still a super admin")
}

func TestAPlainDriverIsNotAnAdmin(t *testing.T) {
	s := newSite(t)
	dan := s.person("Dan Driver", "driver")
	s.want(s.as(dan, "driver", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "applying as a driver")
	me := read[map[string]any](t, s.as(dan, "driver", "GET", "/v1/me", ""))
	if me["role"] != "driver" || me["admin_role"] != nil || me["driver_status"] != "pending" {
		t.Fatalf("/v1/me: %v", me)
	}
	s.want(s.as(dan, "driver", "GET", "/v1/driver/me", ""), http.StatusOK, "a driver on the driver side")
	for _, path := range []string{"/v1/admin/overview", "/v1/admin/users", "/v1/admin/admins"} {
		// Even a token that claims to be an admin counts for nothing.
		for _, claim := range []string{"driver", "super_admin"} {
			s.want(s.as(dan, claim, "GET", path, ""), http.StatusForbidden, "a driver on "+path+" with a "+claim+" token")
		}
	}
	// And a rider is still refused on the driver side.
	ria := s.person("Ria Rider", "rider")
	s.want(s.as(ria, "rider", "GET", "/v1/driver/me", ""), http.StatusForbidden, "a rider on the driver side")
}
