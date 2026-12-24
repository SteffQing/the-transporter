package trip

import (
	"context"
	"net/http"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

// A driver can ride, but never on a trip they drive: it isn't in their search,
// and asking for a seat is refused.
func TestADriverDoesNotFindOrBookTheirOwnTrip(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	dep := time.Now().Add(3 * time.Hour).Truncate(time.Second)
	tripID, driver := dbtest.Trip(t, pool, "published", dep)
	rider := dbtest.User(t, pool, "Ria Rider")
	lat1, lng1, lat2, lng2 := 7.8023, 6.7429, 7.7820, 6.7230
	q := SearchQuery{FromCity: "Lokoja", ToCity: "Ganaja", Date: dep.In(lagos).Format("2006-01-02"), SearchRadiusKm: 25,
		FromLat: &lat1, FromLng: &lng1, ToLat: &lat2, ToLng: &lng2}

	q.PassengerID = rider
	if res, err := s.Search(ctx, q); err != nil || len(res) != 1 || res[0].TripID != tripID {
		t.Fatalf("a rider should find the trip: %+v, %v", res, err)
	}
	q.PassengerID = driver
	if res, err := s.Search(ctx, q); err != nil || len(res) != 0 {
		t.Fatalf("the driver should not find their own trip: %+v, %v", res, err)
	}
	if _, err := s.Request(ctx, driver, tripID, RequestInput{BoardM: 0, AlightM: 1000, Seats: 1}); httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("booking their own trip: %v", err)
	}
}

// Someone whose own vehicle is the trip's car can't book a seat in it, even
// when another driver is at the wheel.
func TestNobodyBooksASeatInTheirOwnVehicle(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(3*time.Hour))
	// dbtest.Driver's car is KJA 482 XA, the same as the trip's.
	owner := dbtest.User(t, pool, "Olu Owner")
	dbtest.Driver(t, pool, owner)
	if _, err := pool.Exec(ctx, `UPDATE drivers SET plate_number = 'kja482xa' WHERE user_id = $1`, owner); err != nil {
		t.Fatal(err) // the same plate, written another way
	}
	if _, err := s.Request(ctx, owner, tripID, RequestInput{BoardM: 0, AlightM: 1000, Seats: 1}); httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("booking a seat in their own vehicle: %v", err)
	}

	// A driver with another car gets past that check. (dbtest.Trip has no
	// route line, so the booking stops later with a 409; never the 400.)
	other := dbtest.User(t, pool, "Oge Other")
	dbtest.Driver(t, pool, other)
	if _, err := pool.Exec(ctx, `UPDATE drivers SET plate_number = 'LAG 1 AA' WHERE user_id = $1`, other); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Request(ctx, other, tripID, RequestInput{BoardM: 0, AlightM: 1000, Seats: 1}); httpStatus(err) != http.StatusConflict {
		t.Fatalf("a driver with another car should get past the own-vehicle check: %v", err)
	}
}
