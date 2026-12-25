// Package verification runs the identity and vehicle checks.
//
//	nin      everyone. With IDENTITY_PROVIDER=ninja (hosted.go) the person does
//	         NIN + selfie + liveness on Ninja's page and we keep only the
//	         outcome: no NIN, no photos. With "manual" they upload the NIN
//	         slip and a selfie for a person to review, and only then do we
//	         keep the NIN, encrypted, with a keyed hash so one NIN can't open
//	         several accounts.
//	licence  drivers: licence number, date of birth and photo, checked by hand
//	         on FRSC's licence status page.
//	vehicle  drivers: plate (checked on FRSC's NVIS page), photos, insurance
//	         (checked on askniid.org), and proof of ownership or the owner's
//	         authorisation.
//
// Uploaded images are deleted the moment a check is decided (vehicle photos
// excepted); only the outcome is kept. That's the NDPA's data-minimisation
// principle and much less to protect.
package verification

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"mime/multipart"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/identity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/files"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
)

const maxFile = 5 << 20 // 5MB per image; apps compress before upload

// kindSpec lists what each check needs.
type kindSpec struct {
	driverOnly bool
	files      []string // required upload field names
	optional   []string
	details    []string // required text fields
	keep       string   // file name prefix kept after review ("" = keep nothing)
}

var kinds = map[string]kindSpec{
	"nin":     {files: []string{"nin_slip", "selfie"}},
	"licence": {driverOnly: true, files: []string{"licence_photo"}, details: []string{"licence_number", "date_of_birth"}},
	"vehicle": {
		driverOnly: true,
		files:      []string{"photo_front", "photo_back", "photo_side", "photo_interior", "insurance_certificate", "ownership_proof"},
		details:    []string{"plate_number"},
		optional:   []string{"insurance_policy"},
		keep:       "photo_",
	},
}

type Check struct {
	ID          int64             `json:"id"`
	UserID      string            `json:"user_id"`
	Kind        string            `json:"kind"`
	Status      string            `json:"status"` // submitted | approved | rejected
	Details     map[string]string `json:"details"`
	Files       []string          `json:"files"`
	Note        string            `json:"note"`
	SubmittedAt time.Time         `json:"submitted_at"`
	ReviewedAt  *time.Time        `json:"reviewed_at"`
}

type Config struct {
	Files  files.Store
	Hosted identity.Provider // nil = manual NIN review
	Prod   bool              // ignore sandbox webhooks in production
}

type Service struct {
	pool     *pgxpool.Pool
	files    files.Store
	consents *consent.Service
	box      *secret.Box
	hosted   identity.Provider
	prod     bool
	alerts   Alerts
	notify   Notifier
}

// Alerts tells admins that a check is waiting for them. Optional.
type Alerts interface{ CheckWaiting() }

func (s *Service) SetAlerts(a Alerts) { s.alerts = a }

// Notifier tells a person how their check went. Optional.
type Notifier interface {
	Send(userID, eventType string, data any)
}

func (s *Service) SetNotifier(n Notifier) { s.notify = n }

func (s *Service) waiting() {
	if s.alerts != nil {
		s.alerts.CheckWaiting()
	}
}

func NewService(cfg Config, pool *pgxpool.Pool, consents *consent.Service, box *secret.Box) *Service {
	return &Service{pool: pool, files: cfg.Files, consents: consents, box: box, hosted: cfg.Hosted, prod: cfg.Prod}
}

// validNIN: 11 digits.
func validNIN(s string) bool { return len(s) == 11 && strings.Trim(s, "0123456789") == "" }

// Submit stores a new check with its files. One check per kind can be under review at a time.
func (s *Service) Submit(ctx context.Context, userID, role, kind string, form *multipart.Form) (Check, error) {
	spec, ok := kinds[kind]
	if !ok {
		return Check{}, httpx.NotFound("unknown check")
	}
	if spec.driverOnly && role != "driver" {
		return Check{}, httpx.Forbidden("apply as a driver first")
	}
	if kind == "nin" && s.hosted != nil {
		return Check{}, &httpx.Error{Status: http.StatusConflict, Code: "use_hosted_check",
			Message: "identity is checked on our partner's page: call POST /v1/verification/nin/start"}
	}
	for _, doc := range []string{consent.PrivacyNotice, consent.IdentityCheck} {
		if err := s.consents.Require(ctx, userID, doc); err != nil {
			return Check{}, err
		}
	}
	details := map[string]string{}
	for _, k := range append(spec.details, spec.optional...) {
		if v := strings.TrimSpace(first(form.Value[k])); v != "" {
			details[k] = strings.ToUpper(v)
		}
	}
	for _, k := range spec.details {
		if details[k] == "" {
			return Check{}, httpx.BadRequest(k + " is required")
		}
	}
	for _, f := range spec.files {
		if len(form.File[f]) == 0 {
			return Check{}, httpx.BadRequest(f + " is required")
		}
	}
	nin := strings.TrimSpace(first(form.Value["nin"]))
	if kind == "nin" && !validNIN(nin) {
		return Check{}, httpx.BadRequest("nin must be your 11-digit NIN")
	}

	var c Check
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var open bool
		if err := tx.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM checks WHERE user_id = $1 AND kind = $2 AND status = 'submitted')`,
			userID, kind).Scan(&open); err != nil {
			return err
		}
		if open {
			return httpx.Conflict("this check is already being reviewed")
		}
		if kind == "nin" {
			if err := s.saveNIN(ctx, tx, userID, nin); err != nil {
				return err
			}
		}
		if err := tx.QueryRow(ctx, `INSERT INTO checks (user_id, kind, details) VALUES ($1, $2, $3) RETURNING id, submitted_at`,
			userID, kind, details).Scan(&c.ID, &c.SubmittedAt); err != nil {
			return err
		}
		names, err := s.saveFiles(ctx, c.ID, form, append(spec.files, spec.optional...))
		c.Files = names
		if err != nil {
			return err
		}
		_, err = tx.Exec(ctx, `UPDATE checks SET files = $2 WHERE id = $1`, c.ID, names)
		return err
	})
	if err != nil {
		s.remove(ctx, c.ID, c.Files)
		return Check{}, err
	}
	c.UserID, c.Kind, c.Status, c.Details = userID, kind, "submitted", details
	s.waiting()
	return c, nil
}

func (s *Service) saveNIN(ctx context.Context, tx pgx.Tx, userID, nin string) error {
	hash := s.box.Hash(nin)
	var other bool
	if err := tx.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM users WHERE nin_hash = $1 AND id <> $2)`, hash, userID).Scan(&other); err != nil {
		return err
	}
	if other {
		return httpx.Conflict("this NIN is already linked to another account. Contact support if that's wrong.")
	}
	enc, err := s.box.Seal(nin)
	if err != nil {
		return err
	}
	_, err = tx.Exec(ctx, `UPDATE users SET nin_enc = $2, nin_hash = $3 WHERE id = $1`, userID, enc, hash)
	return err
}

func fileKey(id int64, name string) string { return fmt.Sprintf("%d/%s", id, name) }

var fileTypes = map[string]string{"image/jpeg": ".jpg", "image/png": ".png", "image/webp": ".webp", "application/pdf": ".pdf"}

// saveFiles returns the names it stored, also when it fails part of the way,
// so the caller can remove them.
func (s *Service) saveFiles(ctx context.Context, id int64, form *multipart.Form, fields []string) ([]string, error) {
	var names []string
	for _, field := range fields {
		fhs := form.File[field]
		if len(fhs) == 0 {
			continue
		}
		if fhs[0].Size > maxFile {
			return names, httpx.BadRequest(field + " is larger than 5MB")
		}
		f, err := fhs[0].Open()
		if err != nil {
			return names, err
		}
		data, err := io.ReadAll(io.LimitReader(f, maxFile+1))
		f.Close()
		if err != nil {
			return names, err
		}
		kind := http.DetectContentType(data)
		ext, ok := fileTypes[kind]
		if !ok {
			return names, httpx.BadRequest(field + " must be a JPG, PNG, WebP or PDF")
		}
		name := field + ext
		names = append(names, name)
		if err := s.files.Put(ctx, fileKey(id, name), kind, data); err != nil {
			return names, fmt.Errorf("store %s: %w", field, err)
		}
	}
	return names, nil
}

// Status is the latest check of each kind for a user (what the app shows on "Verification").
func (s *Service) Status(ctx context.Context, userID string) ([]Check, error) {
	rows, err := s.pool.Query(ctx, `SELECT DISTINCT ON (kind) id, user_id, kind, status, details, files, note, submitted_at, reviewed_at
		FROM checks WHERE user_id = $1 ORDER BY kind, submitted_at DESC`, userID)
	if err != nil {
		return nil, err
	}
	return collect(rows)
}

func collect(rows pgx.Rows) ([]Check, error) {
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Check, error) {
		var c Check
		err := row.Scan(&c.ID, &c.UserID, &c.Kind, &c.Status, &c.Details, &c.Files, &c.Note, &c.SubmittedAt, &c.ReviewedAt)
		return c, err
	})
}

// ---------- review ----------

// QueueItem is a check waiting for review, with who submitted it.
type QueueItem struct {
	Check
	FullName string  `json:"full_name"`
	Email    string  `json:"email"`
	Phone    *string `json:"phone"`
	NIN      string  `json:"nin,omitempty"` // nin checks only, so the reviewer can match it to the slip
}

func (s *Service) Queue(ctx context.Context) ([]QueueItem, error) {
	rows, err := s.pool.Query(ctx, `SELECT c.id, c.user_id, c.kind, c.status, c.details, c.files, c.note, c.submitted_at, c.reviewed_at,
			u.full_name, u.email, u.phone, u.nin_enc
		FROM checks c JOIN users u ON u.id = c.user_id
		WHERE c.status = 'submitted' ORDER BY c.submitted_at LIMIT 200`)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (QueueItem, error) {
		var q QueueItem
		var enc []byte
		err := row.Scan(&q.ID, &q.UserID, &q.Kind, &q.Status, &q.Details, &q.Files, &q.Note, &q.SubmittedAt, &q.ReviewedAt,
			&q.FullName, &q.Email, &q.Phone, &enc)
		if err == nil && q.Kind == "nin" && enc != nil {
			q.NIN, err = s.box.Open(enc)
		}
		return q, err
	})
}

// File opens an uploaded file, if it still exists.
func (s *Service) File(ctx context.Context, id int64, name string) (io.ReadCloser, error) {
	var names []string
	if err := s.pool.QueryRow(ctx, `SELECT files FROM checks WHERE id = $1`, id).Scan(&names); err != nil {
		return nil, httpx.NotFound("check not found")
	}
	for _, f := range names {
		if f == name { // only names we stored: no path traversal
			r, err := s.files.Get(ctx, fileKey(id, f))
			if !errors.Is(err, files.ErrNotFound) {
				return r, err
			}
			break
		}
	}
	return nil, httpx.NotFound("file not found (files are deleted after review)")
}

// Decide approves or rejects a check, updates the person's verified status,
// deletes the uploads we no longer need and tells the person. reviewerID "" means the
// identity provider decided it.
func (s *Service) Decide(ctx context.Context, reviewerID string, id int64, approve bool, note string) error {
	var c Check
	var canDrive bool
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		err := tx.QueryRow(ctx, `SELECT id, user_id, kind, files FROM checks WHERE id = $1 AND status = 'submitted' FOR UPDATE`, id).
			Scan(&c.ID, &c.UserID, &c.Kind, &c.Files)
		if db.IsNoRows(err) {
			return httpx.Conflict("this check isn't waiting for review")
		}
		if err != nil {
			return err
		}
		status := map[bool]string{true: "approved", false: "rejected"}[approve]
		keep := []string{} // never NULL
		for _, f := range c.Files {
			if p := kinds[c.Kind].keep; p != "" && strings.HasPrefix(f, p) {
				keep = append(keep, f)
			}
		}
		if _, err := tx.Exec(ctx, `UPDATE checks SET status = $2, note = $3, reviewed_by = NULLIF($4, '')::uuid, reviewed_at = now(), files = $5 WHERE id = $1`,
			id, status, note, reviewerID, keep); err != nil {
			return err
		}
		if reviewerID != "" {
			action := map[bool]string{true: activity.CheckApproved, false: activity.CheckRejected}[approve]
			if err := activity.Log(ctx, tx, activity.Entry{AdminID: reviewerID, Action: action, PersonID: c.UserID, Detail: c.Kind, Reason: note}); err != nil {
				return err
			}
		}
		if !approve {
			return nil
		}
		switch c.Kind {
		case "nin":
			_, err = tx.Exec(ctx, `UPDATE users SET id_verified_at = now() WHERE id = $1`, c.UserID)
		case "licence":
			_, err = tx.Exec(ctx, `UPDATE drivers SET licence_verified_at = now() WHERE user_id = $1`, c.UserID)
		case "vehicle":
			_, err = tx.Exec(ctx, `UPDATE drivers SET vehicle_verified_at = now() WHERE user_id = $1`, c.UserID)
		}
		if err != nil {
			return err
		}
		// All three checks passed: the driver is approved automatically.
		_, err = tx.Exec(ctx, `UPDATE drivers d SET status = 'approved' FROM users u
			WHERE d.user_id = $1 AND u.id = d.user_id AND d.status = 'pending'
			  AND u.id_verified_at IS NOT NULL AND d.licence_verified_at IS NOT NULL AND d.vehicle_verified_at IS NOT NULL`, c.UserID)
		if err != nil {
			return err
		}
		// Also true when an approved driver's new vehicle passes.
		return tx.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM drivers d JOIN users u ON u.id = d.user_id
			WHERE d.user_id = $1 AND d.status = 'approved'
			  AND u.id_verified_at IS NOT NULL AND d.licence_verified_at IS NOT NULL AND d.vehicle_verified_at IS NOT NULL)`, c.UserID).Scan(&canDrive)
	})
	if err != nil {
		return err
	}
	s.deleteUploads(ctx, c)
	s.tell(c, approve, canDrive)
	return nil
}

// tell sends one event: the last check a driver needed says they can drive,
// any other names the check, so the app can open its page.
func (s *Service) tell(c Check, approved, canDrive bool) {
	if s.notify == nil {
		return
	}
	event := "check." + c.Kind + "_rejected"
	switch {
	case canDrive:
		event = "driver.approved"
	case approved:
		event = "check." + c.Kind + "_approved"
	}
	s.notify.Send(c.UserID, event, map[string]string{})
}

func (s *Service) deleteUploads(ctx context.Context, c Check) {
	keepPrefix := kinds[c.Kind].keep
	var gone []string
	for _, f := range c.Files {
		if keepPrefix != "" && strings.HasPrefix(f, keepPrefix) {
			continue
		}
		gone = append(gone, f)
	}
	s.remove(ctx, c.ID, gone)
}

// remove finishes even if the request that asked has gone: these are people's
// identity papers.
func (s *Service) remove(ctx context.Context, id int64, names []string) {
	ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), time.Minute)
	defer cancel()
	for _, name := range names {
		if err := s.files.Delete(ctx, fileKey(id, name)); err != nil {
			slog.Error("an uploaded file was not deleted", "check", id, "file", name, "err", err)
		}
	}
}

// Uploads finds every file a person sent that we still have; remove deletes them.
func (s *Service) Uploads(ctx context.Context, userID string) (remove func(), err error) {
	rows, err := s.pool.Query(ctx, `SELECT id, user_id, kind, status, details, files, note, submitted_at, reviewed_at
		FROM checks WHERE user_id = $1`, userID)
	if err != nil {
		return nil, err
	}
	checks, err := collect(rows)
	if err != nil {
		return nil, err
	}
	return func() {
		for _, c := range checks {
			s.remove(ctx, c.ID, c.Files)
		}
	}, nil
}

func first(v []string) string {
	if len(v) == 0 {
		return ""
	}
	return v[0]
}

// WithdrawVehicle runs inside the transaction that deletes a driver's
// vehicle. Vehicle papers belong to the vehicle, so its checks become
// 'withdrawn' (the history still shows what was approved), the vehicle is no
// longer verified, and the new vehicle needs its own papers. The returned
// func deletes the kept vehicle photos; call it after the transaction commits.
func (s *Service) WithdrawVehicle(ctx context.Context, tx pgx.Tx, userID string) (func(), error) {
	type gone struct {
		id    int64
		files []string
	}
	rows, err := tx.Query(ctx, `SELECT id, files FROM checks
		WHERE user_id = $1 AND kind = 'vehicle' AND status IN ('submitted', 'approved') FOR UPDATE`, userID)
	if err != nil {
		return nil, err
	}
	all, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (gone, error) {
		var g gone
		err := row.Scan(&g.id, &g.files)
		return g, err
	})
	if err != nil {
		return nil, err
	}
	if _, err := tx.Exec(ctx, `UPDATE checks SET status = 'withdrawn', files = '{}',
			note = 'You deleted this vehicle. Send the papers for your new one.'
		WHERE user_id = $1 AND kind = 'vehicle' AND status IN ('submitted', 'approved')`, userID); err != nil {
		return nil, err
	}
	if _, err := tx.Exec(ctx, `UPDATE drivers SET vehicle_verified_at = NULL WHERE user_id = $1`, userID); err != nil {
		return nil, err
	}
	return func() {
		for _, g := range all {
			s.remove(ctx, g.id, g.files)
		}
	}, nil
}
