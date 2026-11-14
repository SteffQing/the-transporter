// Package verification runs the identity and vehicle checks. Each check goes
// to a Checker first (identity.go); today that's Manual, so a person reviews
// everything in the admin dashboard.
//
//	nin      everyone: NIN + slip photo + selfie. The NIN is kept, encrypted,
//	         so a lookup provider can re-check it later; its keyed hash stops
//	         one NIN opening several accounts. The reviewer scans the slip's
//	         QR with NIMC's MobileID app and compares the photo with the selfie.
//	licence  drivers: licence number + photo, checked in FRSC's app.
//	vehicle  drivers: plate, photos, insurance (checked on askniid.org), and
//	         proof of ownership or the owner's authorisation.
//
// Uploaded images are deleted the moment a check is decided (vehicle photos
// excepted); only the outcome is kept. That's the NDPA's data-minimisation
// principle and much less to protect.
package verification

import (
	"context"
	"fmt"
	"io"
	"mime/multipart"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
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
	"licence": {driverOnly: true, files: []string{"licence_photo"}, details: []string{"licence_number"}},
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
	UploadDir string
	Provider  string // IDENTITY_PROVIDER
}

type Service struct {
	pool     *pgxpool.Pool
	dir      string
	consents *consent.Service
	box      *secret.Box
	checker  Checker
}

func NewService(cfg Config, pool *pgxpool.Pool, consents *consent.Service, box *secret.Box) (*Service, error) {
	if err := os.MkdirAll(cfg.UploadDir, 0o700); err != nil {
		return nil, fmt.Errorf("upload dir: %w", err)
	}
	checker, err := newChecker(cfg.Provider)
	if err != nil {
		return nil, err
	}
	return &Service{pool: pool, dir: cfg.UploadDir, consents: consents, box: box, checker: checker}, nil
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
		names, err := s.saveFiles(c.ID, form, append(spec.files, spec.optional...))
		if err != nil {
			return err
		}
		_, err = tx.Exec(ctx, `UPDATE checks SET files = $2 WHERE id = $1`, c.ID, names)
		c.Files = names
		return err
	})
	if err != nil {
		_ = os.RemoveAll(s.checkDir(c.ID))
		return Check{}, err
	}
	c.UserID, c.Kind, c.Status, c.Details = userID, kind, "submitted", details
	return s.runChecker(ctx, c, nin)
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

// runChecker hands a new check to the configured Checker. Manual always
// says "review"; a lookup provider may decide it on the spot.
func (s *Service) runChecker(ctx context.Context, c Check, nin string) (Check, error) {
	files := map[string]string{}
	for _, f := range c.Files {
		files[strings.TrimSuffix(f, filepath.Ext(f))] = filepath.Join(s.checkDir(c.ID), f)
	}
	out, err := s.checker.Run(ctx, CheckInput{Kind: c.Kind, NIN: nin, Details: c.Details, Files: files})
	if err != nil || out.Decision == "review" || out.Decision == "" {
		// A provider outage must never block someone: fall back to a person.
		return c, nil
	}
	if err := s.Decide(ctx, "", c.ID, out.Decision == "approve", s.checker.Name()+": "+out.Note); err != nil {
		return c, err
	}
	c.Status = map[bool]string{true: "approved", false: "rejected"}[out.Decision == "approve"]
	c.Note = out.Note
	return c, nil
}

func (s *Service) checkDir(id int64) string { return filepath.Join(s.dir, fmt.Sprint(id)) }

func (s *Service) saveFiles(id int64, form *multipart.Form, fields []string) ([]string, error) {
	dir := s.checkDir(id)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, err
	}
	var names []string
	for _, field := range fields {
		fhs := form.File[field]
		if len(fhs) == 0 {
			continue
		}
		fh := fhs[0]
		if fh.Size > maxFile {
			return nil, httpx.BadRequest(field + " is larger than 5MB")
		}
		f, err := fh.Open()
		if err != nil {
			return nil, err
		}
		head := make([]byte, 512)
		n, _ := io.ReadFull(f, head)
		ext, ok := map[string]string{"image/jpeg": ".jpg", "image/png": ".png", "image/webp": ".webp", "application/pdf": ".pdf"}[http.DetectContentType(head[:n])]
		if !ok {
			f.Close()
			return nil, httpx.BadRequest(field + " must be a JPG, PNG, WebP or PDF")
		}
		name := field + ext
		out, err := os.OpenFile(filepath.Join(dir, name), os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
		if err == nil {
			_, err = io.Copy(out, io.MultiReader(strings.NewReader(string(head[:n])), f))
			out.Close()
		}
		f.Close()
		if err != nil {
			return nil, err
		}
		names = append(names, name)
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

// FilePath returns the on-disk path of an uploaded file, if it still exists.
func (s *Service) FilePath(ctx context.Context, id int64, name string) (string, error) {
	var files []string
	if err := s.pool.QueryRow(ctx, `SELECT files FROM checks WHERE id = $1`, id).Scan(&files); err != nil {
		return "", httpx.NotFound("check not found")
	}
	for _, f := range files {
		if f == name { // only names we stored: no path traversal
			return filepath.Join(s.checkDir(id), f), nil
		}
	}
	return "", httpx.NotFound("file not found (files are deleted after review)")
}

// Decide approves or rejects a check, updates the person's verified status,
// and deletes the uploads we no longer need. reviewerID "" means a Checker
// decided it automatically.
func (s *Service) Decide(ctx context.Context, reviewerID string, id int64, approve bool, note string) error {
	var c Check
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
		return err
	})
	if err != nil {
		return err
	}
	s.deleteUploads(c)
	return nil
}

func (s *Service) deleteUploads(c Check) {
	keepPrefix := kinds[c.Kind].keep
	for _, f := range c.Files {
		if keepPrefix != "" && strings.HasPrefix(f, keepPrefix) {
			continue
		}
		_ = os.Remove(filepath.Join(s.checkDir(c.ID), f))
	}
	_ = os.Remove(s.checkDir(c.ID)) // only succeeds if empty
}

func first(v []string) string {
	if len(v) == 0 {
		return ""
	}
	return v[0]
}
