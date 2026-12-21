package admin

import (
	"context"
	"net/http"
	"slices"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Admin is someone who can use the admin site.
type Admin struct {
	ID       string     `json:"id"`
	Email    string     `json:"email"`
	FullName string     `json:"full_name"`
	Role     string     `json:"role"` // admin | super_admin
	SeenAt   *time.Time `json:"seen_at"`
}

func (s *store) admins(ctx context.Context) ([]Admin, error) {
	// A refresh token is made at sign-in and about every 15 minutes of use.
	rows, err := s.pool.Query(ctx, `SELECT u.id::text, u.email::text, u.full_name, u.role,
			(SELECT max(t.created_at) FROM refresh_tokens t WHERE t.user_id = u.id)
		FROM users u WHERE u.role IN ('admin', 'super_admin') ORDER BY u.role DESC, u.full_name, u.email`)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, pgx.RowToStructByPos[Admin])
}

// staff runs fn in a transaction that holds every super admin's row, so two of
// them can't remove each other at the same moment and leave nobody. The caller
// must still be a super admin once the lock is theirs.
func (s *store) staff(ctx context.Context, callerID string, fn func(tx pgx.Tx, supers []string) error) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		// The rows are locked in one order; the roles are read after that.
		if _, err := tx.Exec(ctx, `SELECT 1 FROM users WHERE role = 'super_admin' ORDER BY id FOR UPDATE`); err != nil {
			return err
		}
		rows, err := tx.Query(ctx, `SELECT id::text FROM users WHERE role = 'super_admin'`)
		if err != nil {
			return err
		}
		supers, err := pgx.CollectRows(rows, pgx.RowTo[string])
		if err != nil {
			return err
		}
		if !slices.Contains(supers, callerID) {
			return httpx.Forbidden("not allowed for your account type")
		}
		return fn(tx, supers)
	})
}

func validRole(role string) error {
	if role != httpx.RoleAdmin && role != httpx.RoleSuperAdmin {
		return httpx.BadRequest("role must be admin or super_admin")
	}
	return nil
}

func (s *store) addAdmin(ctx context.Context, callerID, email, role string) error {
	return s.staff(ctx, callerID, func(tx pgx.Tx, _ []string) error {
		var id, now string
		var drives, blocked bool
		err := tx.QueryRow(ctx, `SELECT u.id::text, u.role, EXISTS (SELECT 1 FROM drivers d WHERE d.user_id = u.id),
				EXISTS (SELECT 1 FROM restrictions r WHERE r.user_id = u.id AND r.kind = 'block' AND r.lifted_at IS NULL)
			FROM users u WHERE u.email = $1 AND u.deleted_at IS NULL FOR UPDATE OF u`, email).Scan(&id, &now, &drives, &blocked)
		switch {
		case db.IsNoRows(err):
			return httpx.NotFound("nobody has signed in with that email yet. Ask them to sign in here once, then add them")
		case err != nil:
			return err
		case httpx.Identity{Role: now}.IsAdmin():
			return httpx.Conflict("they are an admin already")
		case drives:
			// One role per account: they would lose the driver side of the app.
			return httpx.Conflict("this is a driver's account. Ask them to use another email for admin work")
		case blocked:
			return httpx.Conflict("this person is blocked. Unblock them first")
		}
		if err := setRole(ctx, tx, id, role); err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: callerID, Action: activity.AdminAdded, PersonID: id, Detail: role})
	})
}

// changeRole moves an admin between the two roles, or with role "" takes
// their access away.
func (s *store) changeRole(ctx context.Context, callerID, id, role string) error {
	return s.staff(ctx, callerID, func(tx pgx.Tx, supers []string) error {
		if id == callerID {
			return httpx.Conflict("you can't change your own role. Ask another super admin")
		}
		var now string
		var drives bool
		err := tx.QueryRow(ctx, `SELECT u.role, EXISTS (SELECT 1 FROM drivers d WHERE d.user_id = u.id)
			FROM users u WHERE u.id::text = $1 FOR UPDATE OF u`, id).Scan(&now, &drives)
		if err != nil && !db.IsNoRows(err) {
			return err
		}
		if !(httpx.Identity{Role: now}).IsAdmin() {
			return httpx.NotFound("they aren't an admin any more. Reload the page")
		}
		if now == role {
			return nil
		}
		if now == httpx.RoleSuperAdmin && len(supers) < 2 {
			return httpx.Conflict("there has to be at least one super admin")
		}
		entry := activity.Entry{AdminID: callerID, Action: activity.AdminChanged, PersonID: id, Detail: role}
		if role == "" {
			entry.Action, entry.Detail = activity.AdminRemoved, now
			if _, err := tx.Exec(ctx, `DELETE FROM device_tokens WHERE user_id = $1 AND platform = 'web'`, id); err != nil {
				return err
			}
			if role = "rider"; drives {
				role = "driver"
			}
		}
		if err := setRole(ctx, tx, id, role); err != nil {
			return err
		}
		return activity.Log(ctx, tx, entry)
	})
}

// setRole also signs them out everywhere, so no session keeps the old role.
func setRole(ctx context.Context, tx pgx.Tx, id, role string) error {
	if _, err := tx.Exec(ctx, `UPDATE users SET role = $2 WHERE id = $1`, id, role); err != nil {
		return err
	}
	_, err := tx.Exec(ctx, `UPDATE refresh_tokens SET revoked_at = now() WHERE user_id = $1 AND revoked_at IS NULL`, id)
	return err
}

func (h *Handler) admins(w http.ResponseWriter, r *http.Request) error {
	as, err := h.store.admins(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"admins": as})
}

func (h *Handler) addAdmin(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Email string `json:"email"`
		Role  string `json:"role"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if in.Email = strings.ToLower(strings.TrimSpace(in.Email)); in.Email == "" {
		return httpx.BadRequest("type their email")
	}
	if err := validRole(in.Role); err != nil {
		return err
	}
	if err := h.store.addAdmin(r.Context(), httpx.Caller(r.Context()).UserID, in.Email, in.Role); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, map[string]string{"role": in.Role})
}

func (h *Handler) changeAdmin(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Role string `json:"role"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := validRole(in.Role); err != nil {
		return err
	}
	if err := h.store.changeRole(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id"), in.Role); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"role": in.Role})
}

func (h *Handler) removeAdmin(w http.ResponseWriter, r *http.Request) error {
	if err := h.store.changeRole(r.Context(), httpx.Caller(r.Context()).UserID, r.PathValue("id"), ""); err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}
