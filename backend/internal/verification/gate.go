package verification

import (
	"context"
	"net/http"
	"strings"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

// Gate decides whether someone may book or publish yet. Its errors say
// exactly what's missing, so the app can send the person to the right screen.
type Gate struct {
	pool     *pgxpool.Pool
	consents *consent.Service
}

func NewGate(pool *pgxpool.Pool, consents *consent.Service) *Gate { return &Gate{pool, consents} }

func notReady(code, msg string) error {
	return &httpx.Error{Status: http.StatusForbidden, Code: code, Message: msg}
}

// CanBook: passengers only need to have accepted the privacy notice. The
// identity check is optional for them; doing it earns a "verified" badge
// that drivers see when deciding whether to approve a request. Drivers are
// the ones who must be checked (CanPublish).
func (g *Gate) CanBook(ctx context.Context, userID string) error {
	if err := restrict.CheckBlocked(ctx, g.pool, userID); err != nil {
		return err
	}
	return g.consents.Require(ctx, userID, consent.PrivacyNotice)
}

func (g *Gate) CanPublish(ctx context.Context, userID string) error {
	if err := restrict.CheckBlocked(ctx, g.pool, userID); err != nil {
		return err
	}
	if err := g.consents.Require(ctx, userID, consent.PrivacyNotice); err != nil {
		return err
	}
	var status string
	var id, licence, vehicle bool
	err := g.pool.QueryRow(ctx, `SELECT d.status, u.id_verified_at IS NOT NULL, d.licence_verified_at IS NOT NULL, d.vehicle_verified_at IS NOT NULL
		FROM drivers d JOIN users u ON u.id = d.user_id WHERE d.user_id = $1`, userID).Scan(&status, &id, &licence, &vehicle)
	if db.IsNoRows(err) {
		return notReady("driver_required", "apply as a driver first")
	}
	if err != nil {
		return err
	}
	if status == "suspended" {
		return notReady("driver_suspended", "Your driver account is suspended. Contact support to sort it out")
	}
	var missing []string
	if !id {
		missing = append(missing, "nin")
	}
	if !licence {
		missing = append(missing, "licence")
	}
	if !vehicle {
		missing = append(missing, "vehicle")
	}
	if len(missing) > 0 {
		return notReady("verification_required:"+strings.Join(missing, ","), "finish your checks before publishing: "+strings.Join(missing, ", "))
	}
	if status != "approved" {
		return notReady("driver_"+status, "your driver account is "+status)
	}
	return nil
}

// VehicleSeats is the passenger seats of the vehicle trips use. A driver who
// deleted all their vehicles has none, and must add one before publishing.
func (g *Gate) VehicleSeats(ctx context.Context, driverID string) (int, error) {
	var seats int
	var plate string
	err := g.pool.QueryRow(ctx, `SELECT seats, plate_number FROM drivers WHERE user_id = $1`, driverID).Scan(&seats, &plate)
	if err == nil && plate == "" {
		return 0, notReady("vehicle_required", "add a vehicle before you publish a trip")
	}
	return seats, err
}
