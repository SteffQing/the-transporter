package verification

import (
	"context"
	"net/http"
	"strings"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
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

func (g *Gate) CanBook(ctx context.Context, userID string) error {
	if err := g.consents.Require(ctx, userID, consent.PrivacyNotice); err != nil {
		return err
	}
	var verified bool
	if err := g.pool.QueryRow(ctx, `SELECT id_verified_at IS NOT NULL FROM users WHERE id = $1`, userID).Scan(&verified); err != nil {
		return err
	}
	if !verified {
		return notReady("verification_required:nin", "verify your identity before booking")
	}
	return g.bankAccount(ctx, userID)
}

// Everyone needs a bank account on file before money can move: passengers
// for refunds, drivers for payouts.
func (g *Gate) bankAccount(ctx context.Context, userID string) error {
	var ok bool
	if err := g.pool.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM bank_accounts WHERE user_id = $1)`, userID).Scan(&ok); err != nil {
		return err
	}
	if !ok {
		return notReady("bank_account_required", "add the bank account for refunds and payouts first")
	}
	return nil
}

func (g *Gate) CanPublish(ctx context.Context, userID string) error {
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
	return g.bankAccount(ctx, userID)
}

func (g *Gate) VehicleSeats(ctx context.Context, driverID string) (int, error) {
	var seats int
	err := g.pool.QueryRow(ctx, `SELECT seats FROM drivers WHERE user_id = $1`, driverID).Scan(&seats)
	return seats, err
}
