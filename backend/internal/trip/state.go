package trip

import "fmt"

// Status is where a trip is in its lifecycle. See docs/trip-lifecycle.md.
type Status string

const (
	Requested     Status = "requested"      // rider asked; we're offering it to drivers
	Matched       Status = "matched"        // a driver accepted and is heading to pickup
	DriverArrived Status = "driver_arrived" // driver is at the pickup point
	InProgress    Status = "in_progress"    // rider on board
	Completed     Status = "completed"
	Cancelled     Status = "cancelled"
)

type Action string

const (
	Accept   Action = "accept"
	Arrive   Action = "arrive"
	Start    Action = "start"
	Complete Action = "complete"
	Cancel   Action = "cancel"
)

// transitions is the whole state machine. Anything not listed is illegal.
var transitions = map[Status]map[Action]Status{
	Requested:     {Accept: Matched, Cancel: Cancelled},
	Matched:       {Arrive: DriverArrived, Cancel: Cancelled},
	DriverArrived: {Start: InProgress, Cancel: Cancelled},
	InProgress:    {Complete: Completed},
}

// Next returns the status after applying action, or an error if illegal.
func Next(from Status, a Action) (Status, error) {
	to, ok := transitions[from][a]
	if !ok {
		return "", fmt.Errorf("cannot %s a trip that is %s", a, from)
	}
	return to, nil
}

// Open reports whether the trip is still active.
func (s Status) Open() bool {
	return s != Completed && s != Cancelled
}

// Who may cancel at each stage. Once the rider is on board, nobody cancels:
// the trip must be completed.
func riderMayCancel(s Status) bool {
	return s == Requested || s == Matched || s == DriverArrived
}

func driverMayCancel(s Status) bool {
	return s == Matched || s == DriverArrived
}

// timestampColumn is the trips column stamped when entering a status.
func timestampColumn(s Status) string {
	switch s {
	case Matched:
		return "matched_at"
	case DriverArrived:
		return "arrived_at"
	case InProgress:
		return "started_at"
	case Completed:
		return "completed_at"
	case Cancelled:
		return "cancelled_at"
	}
	return ""
}
