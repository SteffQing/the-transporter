package admin_test

import (
	"net/http"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

type vehicleList struct {
	Vehicles []struct {
		ID          string `json:"id"`
		PlateNumber string `json:"plate_number"`
		Seats       int    `json:"seats"`
	} `json:"vehicles"`
}

const secondCar = `{"vehicle_make":"Honda","vehicle_model":"Pilot","vehicle_color":"Black","plate_number":"lag 777 aa","seats":6}`

// A driver keeps a list of vehicles. Trips use the first one, which is copied
// onto the drivers row; deleting it moves the next one up.
func TestADriverCanHaveSeveralVehicles(t *testing.T) {
	s := newSite(t)
	dan := s.person("Dan Driver", "rider")
	s.want(s.as(dan, "rider", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "applying")
	plate := func() string {
		return dbtest.One[string](t, s.pool, `SELECT plate_number FROM drivers WHERE user_id = $1`, dan)
	}
	list := func() vehicleList {
		w := s.as(dan, "driver", "GET", "/v1/driver/vehicles", "")
		s.want(w, http.StatusOK, "listing vehicles")
		return read[vehicleList](t, w)
	}

	if l := list(); len(l.Vehicles) != 1 || l.Vehicles[0].PlateNumber != "ABC 123 XY" {
		t.Fatalf("after applying: %+v", l)
	}

	s.want(s.as(dan, "driver", "POST", "/v1/driver/vehicles", secondCar), http.StatusCreated, "adding a second vehicle")
	s.want(s.as(dan, "driver", "POST", "/v1/driver/vehicles", secondCar), http.StatusConflict, "the same plate twice")
	s.want(s.as(dan, "driver", "POST", "/v1/driver/vehicles", `{"vehicle_make":"Kia","plate_number":"x","seats":4}`), http.StatusBadRequest, "no model")
	s.want(s.as(dan, "driver", "POST", "/v1/driver/vehicles", `{"vehicle_make":"Kia","vehicle_model":"Rio","plate_number":"x","seats":9,"vehicle_type":"car"}`), http.StatusBadRequest, "too many seats for a car")
	l := list()
	if len(l.Vehicles) != 2 || l.Vehicles[1].PlateNumber != "LAG 777 AA" {
		t.Fatalf("after adding: %+v", l)
	}
	if plate() != "ABC 123 XY" {
		t.Fatalf("trips should still use the first vehicle, got %s", plate())
	}

	// Deleting the first moves the second up.
	s.want(s.as(dan, "driver", "DELETE", "/v1/driver/vehicles/"+l.Vehicles[0].ID, ""), http.StatusNoContent, "deleting the first")
	if plate() != "LAG 777 AA" || dbtest.One[int](t, s.pool, `SELECT seats FROM drivers WHERE user_id = $1`, dan) != 6 {
		t.Fatalf("the second vehicle should now be the one trips use, got %s", plate())
	}

	// Deleting the last leaves nothing, and publishing asks for a vehicle.
	s.want(s.as(dan, "driver", "DELETE", "/v1/driver/vehicles/"+l.Vehicles[1].ID, ""), http.StatusNoContent, "deleting the last")
	if len(list().Vehicles) != 0 || plate() != "" {
		t.Fatalf("no vehicles should be left, plate %q", plate())
	}
	if _, err := s.gate.VehicleSeats(t.Context(), dan); err == nil {
		t.Fatal("a driver with no vehicle should not get seats to publish with")
	}

	// Adding one again makes it the one trips use.
	s.want(s.as(dan, "driver", "POST", "/v1/driver/vehicles", secondCar), http.StatusCreated, "adding it back")
	if plate() != "LAG 777 AA" {
		t.Fatalf("after adding back, plate %s", plate())
	}
}

func TestOnlyTheDriverCanSeeOrDeleteTheirVehicles(t *testing.T) {
	s := newSite(t)
	dan := s.person("Dan Driver", "rider")
	eve := s.person("Eve Driver", "rider")
	ria := s.person("Ria Rider", "rider")
	s.want(s.as(dan, "rider", "POST", "/v1/driver/apply", applyBody), http.StatusAccepted, "dan applies")
	s.want(s.as(eve, "rider", "POST", "/v1/driver/apply", secondCar), http.StatusAccepted, "eve applies")
	dans := read[vehicleList](t, s.as(dan, "driver", "GET", "/v1/driver/vehicles", ""))

	s.want(s.as(eve, "driver", "DELETE", "/v1/driver/vehicles/"+dans.Vehicles[0].ID, ""), http.StatusNotFound, "another driver deleting dan's vehicle")
	s.want(s.as(eve, "driver", "DELETE", "/v1/driver/vehicles/not-an-id", ""), http.StatusNotFound, "a made-up id")
	if eves := read[vehicleList](t, s.as(eve, "driver", "GET", "/v1/driver/vehicles", "")); len(eves.Vehicles) != 1 || eves.Vehicles[0].PlateNumber != "LAG 777 AA" {
		t.Fatalf("eve should see only her own vehicle: %+v", eves)
	}
	for _, call := range [][2]string{{"GET", "/v1/driver/vehicles"}, {"POST", "/v1/driver/vehicles"}, {"DELETE", "/v1/driver/vehicles/" + dans.Vehicles[0].ID}} {
		s.want(s.as(ria, "rider", call[0], call[1], secondCar), http.StatusForbidden, "a rider on "+call[0]+" "+call[1])
	}
	if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM vehicles WHERE driver_id = $1`, dan); n != 1 {
		t.Fatalf("dan's vehicle should still be there, got %d", n)
	}
}
