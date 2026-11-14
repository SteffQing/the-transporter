package verification

import (
	"context"
	"fmt"
)

// Checker is whoever looks at a check first. Today that's Manual: everything
// waits for a person in the admin dashboard. A lookup provider (Dojah,
// Prembly, Ninja...) implements the same interface later, so switching is a
// config change (IDENTITY_PROVIDER) and one new file, not a rewrite.
//
// A provider that can say "approve" or "reject" on its own decides the check
// immediately; "review" leaves it in the admin queue (for example a selfie
// match that's close but not certain).
type Checker interface {
	Name() string
	Run(ctx context.Context, in CheckInput) (Outcome, error)
}

type CheckInput struct {
	Kind    string            // nin | licence | vehicle
	NIN     string            // nin checks only, plaintext in memory only
	Details map[string]string // licence_number, plate_number...
	Files   map[string]string // field name -> path on disk (selfie, nin_slip...)
}

type Outcome struct {
	Decision string // review | approve | reject
	Note     string // shown to the person when rejected
}

// Manual sends everything to the admin queue.
type Manual struct{}

func (Manual) Name() string { return "manual" }

func (Manual) Run(context.Context, CheckInput) (Outcome, error) {
	return Outcome{Decision: "review"}, nil
}

func newChecker(name string) (Checker, error) {
	switch name {
	case "", "manual":
		return Manual{}, nil
	}
	return nil, fmt.Errorf("IDENTITY_PROVIDER %q is not implemented yet (only \"manual\")", name)
}
