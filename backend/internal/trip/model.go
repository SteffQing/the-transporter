// Package trip is the heart of the product: drivers publish trips they're
// already making (an origin, destination, departure time, seats and a
// contribution per seat). The road route is planned and stored; passengers
// request seats on any compatible segment along it.
//
// Files: model.go (types and rules), store.go (SQL), trips.go and
// bookings.go (business rules), worker.go (timeouts), tracking.go (live
// location), handler.go (HTTP).
package trip

import "time"

type TripStatus string

const (
	Published  TripStatus = "published"
	InProgress TripStatus = "in_progress"
	TripDone   TripStatus = "completed"
	TripOff    TripStatus = "cancelled"
)

type BookingStatus string

const (
	Pending   BookingStatus = "pending"   // waiting for the driver
	Approved  BookingStatus = "approved"  // passenger must pay by pay_by; seat held
	Confirmed BookingStatus = "confirmed" // paid
	Declined  BookingStatus = "declined"
	Released  BookingStatus = "released" // not paid in time
	Expired   BookingStatus = "expired"  // trip left before the driver answered
	Cancelled BookingStatus = "cancelled"
	Completed BookingStatus = "completed"
	NoShow    BookingStatus = "no_show" // paid, wasn't at the pickup stop; part refunded
)

// bookingTransitions is the whole booking state machine.
var bookingTransitions = map[BookingStatus][]BookingStatus{
	Pending:   {Approved, Declined, Expired, Cancelled},
	Approved:  {Confirmed, Released, Cancelled},
	Confirmed: {Completed, Cancelled, NoShow},
}

func canMove(from, to BookingStatus) bool {
	for _, s := range bookingTransitions[from] {
		if s == to {
			return true
		}
	}
	return false
}

// holdsSeat: approved bookings hold their seat during the payment window.
func (s BookingStatus) holdsSeat() bool { return s == Approved || s == Confirmed }

// Stop is a timetable anchor (the origin or destination), or a calculated
// point along the route used for passenger boarding/alighting.
type Stop struct {
	Seq               int       `json:"seq"`
	Name              string    `json:"name"`
	Area              string    `json:"area"`
	City              string    `json:"city"`
	Lat               float64   `json:"lat"`
	Lng               float64   `json:"lng"`
	MinutesAfterStart int       `json:"minutes_after_start"`
	At                time.Time `json:"at"` // planned time at this stop
	DistanceFromStart int       `json:"distance_from_start_m"`
}

// How a trip handles booking requests.
const (
	ApprovalManual = "manual" // the driver approves each request
	ApprovalAuto   = "auto"   // requests are approved straight away; the passenger can pay at once
)

type Trip struct {
	ID               string     `json:"id"`
	DriverID         string     `json:"driver_id"`
	Status           TripStatus `json:"status"`
	Approval         string     `json:"approval"`
	DepartureAt      time.Time  `json:"departure_at"`
	SeatsTotal       int        `json:"seats_total"`
	ContributionKobo int64      `json:"contribution_kobo"`
	TotalDistanceM   int        `json:"total_distance_m"`
	Notes            string     `json:"notes"`
	CancelReason     *string    `json:"cancel_reason"`
	Stops            []Stop     `json:"stops"`
	// route is the driving road between the origin and destination; loads from
	// trips.route. Never serialised: riders pick positions along it via search.
	route *tripRoute
}

// DriverCard is what a passenger sees about the driver: enough to decide.
type DriverCard struct {
	UserID         string   `json:"user_id"`
	Name           string   `json:"name"` // "Adebayo O."
	Initials       string   `json:"initials"`
	Rating         *float64 `json:"rating"` // nil until the first rating
	Trips          int      `json:"trips"`
	Photo          *string  `json:"photo"` // GET /v1/photos/{photo}; nil shows initials
	IDVerified     bool     `json:"id_verified"`
	VehicleChecked bool     `json:"vehicle_checked"`
	VehicleMake    string   `json:"vehicle_make"`
	VehicleModel   string   `json:"vehicle_model"`
	VehicleColor   string   `json:"vehicle_color"`
	PlateNumber    string   `json:"plate_number"`
	VehicleType    string   `json:"vehicle_type"` // car, suv, minibus or bus
}

type Booking struct {
	ID          string `json:"id"`
	TripID      string `json:"trip_id"`
	PassengerID string `json:"passenger_id"`
	// Where the passenger boards and gets off: metres along the trip's route
	// from its start (0 = origin). Name, time and coordinates are snapshotted
	// when the request is made.
	BoardM       int           `json:"board_m"`
	AlightM      int           `json:"alight_m"`
	BoardName    string        `json:"board_name"`
	AlightName   string        `json:"alight_name"`
	BoardAt      time.Time     `json:"board_at"`
	AlightAt     time.Time     `json:"alight_at"`
	BoardLat     float64       `json:"board_lat"`
	BoardLng     float64       `json:"board_lng"`
	AlightLat    float64       `json:"alight_lat"`
	AlightLng    float64       `json:"alight_lng"`
	Seats        int           `json:"seats"`
	AmountKobo   int64         `json:"amount_kobo"`
	Status       BookingStatus `json:"status"`
	PayBy        *time.Time    `json:"pay_by"`
	BoardingCode string        `json:"boarding_code,omitempty"` // passenger's eyes only
	BoardedAt    *time.Time    `json:"boarded_at"`              // set when the driver entered the code at pickup
	// The driver waited at the pickup stop and reported the passenger
	// missing. Boarding later clears it. NoShowFeeKobo is what was kept
	// when the trip ended (the rest was refunded).
	NoShowAt      *time.Time `json:"no_show_at"`
	NoShowFeeKobo int64      `json:"no_show_fee_kobo"`
	CancelFeeKobo int64      `json:"cancel_fee_kobo"` // kept because the passenger cancelled late
	CancelReason  *string    `json:"cancel_reason"`
	CreatedAt     time.Time  `json:"created_at"`
	// The version of the commission and refund rules this booking was made
	// under (internal/rules). Nil only for a booking that predates them.
	RulesID *int64 `json:"-"`
}
