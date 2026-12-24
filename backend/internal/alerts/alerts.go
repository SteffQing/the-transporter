// Package alerts tells admins that a check or a withdrawal is waiting for them:
// at once in browsers where they turned alerts on, and by email for everyone
// else. Neither says who, how much or which bank: lock screens are public.
package alerts

import (
	"context"
	"fmt"
	"log/slog"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mail"
	"github.com/steffqing/the-transporter/backend/internal/push"
)

const (
	mailGap = 15 * time.Minute
	// Sign-in codes share the mail provider's free daily allowance (100 with
	// Resend), so alerts stop well before they could lock people out.
	mailPerDay = 50
)

type Service struct {
	pool *pgxpool.Pool
	push *push.Service
	mail mail.Sender
	site string
}

func New(pool *pgxpool.Pool, p *push.Service, m mail.Sender, siteURL string) *Service {
	return &Service{pool: pool, push: p, mail: m, site: strings.TrimRight(siteURL, "/")}
}

// CheckWaiting runs when a check starts waiting for review.
func (s *Service) CheckWaiting() {
	go s.browsers([]string{httpx.RoleAdmin, httpx.RoleSuperAdmin}, "A check is waiting", "Open the admin site to review it.", "/checks")
}

// WithdrawalWaiting runs when a withdrawal starts waiting for approval.
func (s *Service) WithdrawalWaiting() {
	go s.browsers([]string{httpx.RoleSuperAdmin}, "A withdrawal is waiting", "Open the admin site to look at it.", "/withdrawals")
}

func (s *Service) browsers(roles []string, title, body, path string) {
	if !s.push.On() {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	rows, err := s.pool.Query(ctx, `SELECT u.id::text FROM users u WHERE u.admin_role = ANY($1)
		AND EXISTS (SELECT 1 FROM device_tokens d WHERE d.user_id = u.id AND d.platform = 'web')`, roles)
	if err != nil {
		slog.Error("alerts: who to push to", "err", err)
		return
	}
	ids, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		slog.Error("alerts: who to push to", "err", err)
		return
	}
	s.push.Alert(ids, title, body, path)
}

// Run sends the emails until ctx ends. It looks at what is waiting instead of
// being told, so nothing is missed across a restart.
func (s *Service) Run(ctx context.Context) {
	t := time.NewTicker(time.Minute)
	defer t.Stop()
	for {
		if err := s.Email(ctx); err != nil && ctx.Err() == nil {
			slog.Error("alerts: email", "err", err)
		}
		select {
		case <-ctx.Done():
			return
		case <-t.C:
		}
	}
}

type recipient struct{ Email, Role string }

// round is one batch of emails, decided under a lock.
type round struct {
	to                  []recipient
	checks, withdrawals int     // waiting now; withdrawals counts people, as the site does
	newChecks, newMoney []int64 // not in an email yet
}

// Email sends one round if something new is waiting and the limits allow it.
func (s *Service) Email(ctx context.Context) error {
	r, err := s.claim(ctx)
	if err != nil || len(r.to) == 0 {
		return err
	}
	var told, toldSuper bool
	for _, p := range r.to {
		withdrawals := r.withdrawals
		if p.Role != httpx.RoleSuperAdmin {
			withdrawals = 0
		}
		subject, body := s.words(r.checks, withdrawals)
		if err := s.mail.Send(ctx, p.Email, subject, body); err != nil {
			slog.Error("alerts: an email was not sent", "err", err)
			continue
		}
		told, toldSuper = true, toldSuper || p.Role == httpx.RoleSuperAdmin
	}
	// Whatever reached nobody stays new and goes in the next round.
	if told {
		if _, err := s.pool.Exec(ctx, `UPDATE checks SET alerted_at = now() WHERE id = ANY($1)`, r.newChecks); err != nil {
			return err
		}
	}
	if toldSuper {
		if _, err := s.pool.Exec(ctx, `UPDATE transfers SET alerted_at = now() WHERE id = ANY($1)`, r.newMoney); err != nil {
			return err
		}
	}
	return nil
}

// claim decides who gets an email now, and counts it against the limits before
// anything is sent, so a crash or a second server can't send it twice.
func (s *Service) claim(ctx context.Context) (round, error) {
	var out round
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if _, err := tx.Exec(ctx, `SELECT pg_advisory_xact_lock(hashtext('alert_emails'))`); err != nil {
			return err
		}
		var r round
		var tooSoon bool
		var today int
		if err := tx.QueryRow(ctx, `SELECT COALESCE(bool_or(sent_at > now() - make_interval(secs => $1::int)), false), COALESCE(SUM(recipients), 0)::int
			FROM alert_emails WHERE sent_at > now() - interval '24 hours'`, int(mailGap.Seconds())).Scan(&tooSoon, &today); err != nil {
			return err
		}
		if tooSoon {
			return nil
		}
		if err := tx.QueryRow(ctx, `SELECT count(*)::int, COALESCE(array_agg(id) FILTER (WHERE alerted_at IS NULL), '{}')
			FROM checks WHERE status = 'submitted'`).Scan(&r.checks, &r.newChecks); err != nil {
			return err
		}
		if err := tx.QueryRow(ctx, `SELECT count(DISTINCT user_id)::int, COALESCE(array_agg(id) FILTER (WHERE alerted_at IS NULL), '{}')
			FROM transfers WHERE status = 'requested'`).Scan(&r.withdrawals, &r.newMoney); err != nil {
			return err
		}
		var roles []string
		if len(r.newChecks) > 0 {
			roles = []string{httpx.RoleAdmin, httpx.RoleSuperAdmin}
		} else if len(r.newMoney) > 0 {
			roles = []string{httpx.RoleSuperAdmin}
		} else {
			return nil
		}
		// A browser with alerts on replaces the email, if this server can push.
		rows, err := tx.Query(ctx, `SELECT u.email::text, u.admin_role FROM users u WHERE u.admin_role = ANY($1) AND u.deleted_at IS NULL
			AND NOT ($2::bool AND EXISTS (SELECT 1 FROM device_tokens d WHERE d.user_id = u.id AND d.platform = 'web'))
			ORDER BY u.admin_role DESC, u.created_at`, roles, s.push.On())
		if err != nil {
			return err
		}
		if r.to, err = pgx.CollectRows(rows, pgx.RowToStructByPos[recipient]); err != nil {
			return err
		}
		if len(r.to) == 0 {
			return nil
		}
		if today+len(r.to) > mailPerDay {
			slog.Warn("alerts: no email, today's limit is used up", "sent", today)
			return nil
		}
		if _, err := tx.Exec(ctx, `DELETE FROM alert_emails WHERE sent_at < now() - interval '7 days'`); err != nil {
			return err
		}
		if _, err := tx.Exec(ctx, `INSERT INTO alert_emails (recipients) VALUES ($1)`, len(r.to)); err != nil {
			return err
		}
		out = r
		return nil
	})
	return out, err
}

func (s *Service) words(checks, withdrawals int) (subject, body string) {
	var lines []string
	if checks > 0 {
		lines = append(lines, count(checks, "check is", "checks are")+" waiting for review.")
	}
	if withdrawals > 0 {
		lines = append(lines, count(withdrawals, "withdrawal is", "withdrawals are")+" waiting for approval.")
	}
	body = strings.Join(lines, "\n") + "\n\nOpen the admin site: " + s.site
	if s.push.On() {
		body += "\n\nTo get alerts in your browser instead of these emails, turn them on under Account."
	}
	return "Something is waiting for you", body
}

func count(n int, one, many string) string {
	if n == 1 {
		return "1 " + one
	}
	return fmt.Sprintf("%d %s", n, many)
}
