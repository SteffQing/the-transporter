package users

import (
	"context"
	"net/http"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Papers are the identity documents someone uploaded.
type Papers interface {
	// Uploads finds a person's files. Calling remove deletes them.
	Uploads(ctx context.Context, userID string) (remove func(), err error)
}

// closeAccount deletes what we hold about a person. Trips, bookings and
// payments stay for our records, but no longer say who they were.
func (h *Handler) closeAccount(w http.ResponseWriter, r *http.Request) error {
	ctx, id := r.Context(), httpx.Caller(r.Context()).UserID
	removePapers, err := h.papers.Uploads(ctx, id)
	if err != nil {
		return err
	}
	var photo *string
	err = pgx.BeginFunc(ctx, h.pool, func(tx pgx.Tx) error {
		var isAdmin bool
		var suspended, blocked, ahead, owed bool
		if err := tx.QueryRow(ctx, `SELECT u.admin_role IS NOT NULL, u.photo,
				EXISTS (SELECT 1 FROM drivers WHERE user_id = u.id AND status = 'suspended'),
				EXISTS (SELECT 1 FROM restrictions WHERE user_id = u.id AND kind = 'block' AND lifted_at IS NULL),
				EXISTS (SELECT 1 FROM trips WHERE driver_id = u.id AND status IN ('published', 'in_progress'))
					OR EXISTS (SELECT 1 FROM bookings WHERE passenger_id = u.id AND status IN ('pending', 'approved', 'confirmed')),
				EXISTS (SELECT 1 FROM transfers WHERE user_id = u.id AND status <> 'sent')
			FROM users u WHERE u.id = $1 AND u.deleted_at IS NULL FOR UPDATE`, id).Scan(&isAdmin, &photo, &suspended, &blocked, &ahead, &owed); err != nil {
			return err
		}
		switch {
		case isAdmin:
			return httpx.Conflict("an admin account can't be deleted from the app")
		case suspended:
			return httpx.Conflict("your driver account is suspended. Message support to delete it")
		case blocked:
			return httpx.Conflict("your account is blocked. Message support to delete it")
		case ahead:
			return httpx.Conflict("you have a trip or booking coming up. Finish or cancel it first")
		case owed:
			return httpx.Conflict("you still have money with us. Withdraw it first, and wait until it's sent")
		}
		for _, sql := range []string{
			`DELETE FROM otp_codes WHERE email = (SELECT email FROM users WHERE id = $1)`,
			`DELETE FROM email_changes WHERE user_id = $1`,
			`DELETE FROM refresh_tokens WHERE user_id = $1`,
			`DELETE FROM passkeys WHERE user_id = $1`,
			`DELETE FROM device_tokens WHERE user_id = $1`,
			`DELETE FROM notifications WHERE user_id = $1`,
			`DELETE FROM bank_accounts WHERE user_id = $1`,
			`DELETE FROM checks WHERE user_id = $1`,
			`DELETE FROM restrictions WHERE user_id = $1`,
			`DELETE FROM vehicles WHERE driver_id = $1`,
			// What they agreed to and when stays as proof; where they were doesn't.
			`UPDATE consents SET ip = '', user_agent = '' WHERE user_id = $1`,
			// Past riders' bookings still need this row to load.
			`UPDATE drivers SET vehicle_make = '', vehicle_model = '', vehicle_color = '', plate_number = '',
				licence_verified_at = NULL, vehicle_verified_at = NULL WHERE user_id = $1`,
			`UPDATE users SET email = 'deleted-' || id || '@deleted.invalid', phone = NULL, full_name = 'Deleted account',
				role = 'rider', admin_role = NULL, photo = NULL, nin_enc = NULL, nin_hash = NULL, id_verified_at = NULL, deleted_at = now() WHERE id = $1`,
		} {
			if _, err := tx.Exec(ctx, sql, id); err != nil {
				return err
			}
		}
		return nil
	})
	if err != nil {
		return err
	}
	removePapers()
	h.dropPhoto(ctx, photo)
	w.WriteHeader(http.StatusNoContent)
	return nil
}
