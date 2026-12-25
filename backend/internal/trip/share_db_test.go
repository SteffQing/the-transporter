package trip

import (
	"context"
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

func TestASharedTripLinkShowsTheCarUntilTheTripIsOver(t *testing.T) {
	j := newJourney(t, "Dele Driver")
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, j.pool, "published", time.Now().Add(3*time.Hour))
	seat := paid(t, j.pool, tripID)
	stranger := dbtest.User(t, j.pool, "Sam Stranger")
	path := "/v1/bookings/" + seat.ID + "/share"

	share := jsonOf[Share](t, j.call(seat.PassengerID, "rider", "POST", path, "", http.StatusOK, "the passenger shares"))
	if len(share.Token) < 20 || !strings.HasSuffix(share.URL, "#"+share.Token) {
		t.Fatalf("share = %+v, want a long token at the end of the url", share)
	}
	again := jsonOf[Share](t, j.call(seat.PassengerID, "rider", "POST", path, "", http.StatusOK, "the passenger shares again"))
	if again.Token != share.Token {
		t.Fatal("sharing again made a second link")
	}
	j.call(stranger, "rider", "POST", path, "", http.StatusNotFound, "someone else shares the booking")
	j.call(driver, "driver", "POST", path, "", http.StatusNotFound, "the driver shares the passenger's booking")
	j.call(stranger, "rider", "POST", path+"/stop", "", http.StatusNotFound, "someone else stops the link")

	// The passenger's own page has the link; the driver's view of it doesn't.
	mine := jsonOf[PassengerBooking](t, j.call(seat.PassengerID, "rider", "GET", "/v1/bookings/"+seat.ID, "", http.StatusOK, "the passenger opens the booking"))
	if mine.ShareURL == nil || *mine.ShareURL != share.URL {
		t.Fatalf("the passenger's booking has share_url %v", mine.ShareURL)
	}
	theirs := jsonOf[PassengerBooking](t, j.call(driver, "driver", "GET", "/v1/bookings/"+seat.ID, "", http.StatusOK, "the driver opens the booking"))
	if theirs.ShareURL != nil {
		t.Fatal("the driver sees the passenger's share link")
	}

	// Anyone with the link, signed in or not, sees the car before it leaves.
	public := "/v1/share/" + share.Token
	w := j.call("", "", "GET", public, "", http.StatusOK, "the contact opens the link")
	if w.Header().Get("Access-Control-Allow-Origin") != "*" || w.Header().Get("Cache-Control") != "no-store" {
		t.Fatalf("headers %v", w.Header())
	}
	if strings.Contains(w.Body.String(), "Pat") || strings.Contains(w.Body.String(), seat.PassengerID) {
		t.Fatalf("the public view tells who the passenger is: %s", w.Body)
	}
	view := jsonOf[SharedTrip](t, w)
	if view.Status != "not_left" || view.DriverName != "Dele" || view.Location != nil || view.Pickup.Name == "" {
		t.Fatalf("before the car leaves: %+v", view)
	}

	// On the road: where the car is, and how old that is.
	exec(t, j.pool, `UPDATE trips SET status = 'in_progress' WHERE id = $1`, tripID)
	j.svc.DriverLocation(ctx, driver, 7.80, 6.74)
	view = jsonOf[SharedTrip](t, j.call("", "", "GET", public, "", http.StatusOK, "the contact looks again"))
	if view.Status != "to_pickup" || view.Location == nil || view.Location.Lat != 7.80 || view.Location.At.After(view.Now) {
		t.Fatalf("on the road: %+v", view)
	}
	exec(t, j.pool, `UPDATE bookings SET boarded_at = now() WHERE id = $1`, seat.ID)
	if v := jsonOf[SharedTrip](t, j.call("", "", "GET", public, "", http.StatusOK, "after boarding")); v.Status != "on_board" {
		t.Fatalf("after boarding the status is %q", v.Status)
	}

	// Stopped: the old link ends; sharing again makes a new one.
	j.call(seat.PassengerID, "rider", "POST", path+"/stop", "", http.StatusOK, "the passenger stops sharing")
	j.call("", "", "GET", public, "", http.StatusGone, "the stopped link")
	next := jsonOf[Share](t, j.call(seat.PassengerID, "rider", "POST", path, "", http.StatusOK, "the passenger shares once more"))
	if next.Token == share.Token {
		t.Fatal("a stopped link came back")
	}
	j.call("", "", "GET", public, "", http.StatusGone, "the stopped link, after a new one")

	// The trip ending ends the link by itself, and nothing can be shared after.
	exec(t, j.pool, `UPDATE trips SET status = 'completed' WHERE id = $1`, tripID)
	j.call("", "", "GET", "/v1/share/"+next.Token, "", http.StatusGone, "the link after the trip")
	j.call(seat.PassengerID, "rider", "POST", path, "", http.StatusConflict, "sharing a finished trip")

	j.call("", "", "GET", "/v1/share/not-a-real-token", "", http.StatusNotFound, "a made-up link")
}

func TestAnUnpaidOrCancelledBookingCantBeFollowed(t *testing.T) {
	j := newJourney(t, "Dele Driver")
	tripID, _ := dbtest.Trip(t, j.pool, "published", time.Now().Add(3*time.Hour))
	waiting := dbtest.AddBooking(t, j.pool, tripID, "approved")
	j.call(waiting.PassengerID, "rider", "POST", "/v1/bookings/"+waiting.ID+"/share", "", http.StatusConflict, "sharing before paying")

	seat := paid(t, j.pool, tripID)
	share := jsonOf[Share](t, j.call(seat.PassengerID, "rider", "POST", "/v1/bookings/"+seat.ID+"/share", "", http.StatusOK, "the passenger shares"))
	exec(t, j.pool, `UPDATE bookings SET status = 'cancelled' WHERE id = $1`, seat.ID)
	j.call("", "", "GET", "/v1/share/"+share.Token, "", http.StatusGone, "the link after cancelling")
}
