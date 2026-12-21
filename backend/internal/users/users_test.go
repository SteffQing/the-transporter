package users

import (
	"bytes"
	"context"
	"encoding/json"
	"image"
	"image/jpeg"
	"mime/multipart"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/files"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

func call(h httpx.Handler, userID, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(http.MethodPost, "/", strings.NewReader(body))
	r = r.WithContext(httpx.WithIdentity(r.Context(), httpx.Identity{UserID: userID}))
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

type papers struct{ removed bool }

func (p *papers) Uploads(context.Context, string) (func(), error) {
	return func() { p.removed = true }, nil
}

func TestImpactCountsFinishedRidesForBothSides(t *testing.T) {
	pool := dbtest.New(t)
	h := NewHandler(pool, files.Dir(t.TempDir()), &papers{})
	trip, driver := dbtest.Trip(t, pool, "completed", time.Now().Add(-3*time.Hour))
	rode := dbtest.AddBooking(t, pool, trip, "completed")
	dbtest.AddBooking(t, pool, trip, "completed")
	dbtest.AddBooking(t, pool, trip, "cancelled")
	for id, want := range map[string]int64{rode.PassengerID: 1650, driver: 3300} { // 10 km each
		var got struct {
			Grams int64 `json:"co2_saved_grams"`
		}
		w := call(h.impact, id, "")
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil || got.Grams != want {
			t.Fatalf("saved %d g, want %d (%s)", got.Grams, want, w.Body)
		}
	}
}

func TestACheckedNameCannotChange(t *testing.T) {
	pool := dbtest.New(t)
	h := NewHandler(pool, files.Dir(t.TempDir()), &papers{})
	id := dbtest.User(t, pool, "Ada Obi")
	if w := call(h.update, id, `{"full_name":"Ada Eze"}`); w.Code != http.StatusOK {
		t.Fatalf("before the check: HTTP %d %s", w.Code, w.Body)
	}
	if _, err := pool.Exec(context.Background(), `UPDATE users SET id_verified_at = now() WHERE id = $1`, id); err != nil {
		t.Fatal(err)
	}
	if w := call(h.update, id, `{"full_name":"Someone Else"}`); w.Code != http.StatusConflict {
		t.Fatalf("after the check: HTTP %d, want 409", w.Code)
	}
	if w := call(h.update, id, `{"full_name":"Ada Eze"}`); w.Code != http.StatusOK {
		t.Fatalf("the same name: HTTP %d, want 200", w.Code)
	}
}

func TestPhotoIsCutToASmallSquare(t *testing.T) {
	var big bytes.Buffer
	if err := jpeg.Encode(&big, image.NewRGBA(image.Rect(0, 0, 1600, 900)), nil); err != nil {
		t.Fatal(err)
	}
	out, err := avatar(big.Bytes())
	if err != nil {
		t.Fatal(err)
	}
	cfg, err := jpeg.DecodeConfig(bytes.NewReader(out))
	if err != nil || cfg.Width != photoEdge || cfg.Height != photoEdge {
		t.Fatalf("%dx%d, %v", cfg.Width, cfg.Height, err)
	}
	if _, err := avatar([]byte("not a photo")); err == nil {
		t.Fatal("took a file that isn't a photo")
	}
}

func upload(t *testing.T, h *Handler, user string) User {
	t.Helper()
	var body bytes.Buffer
	form := multipart.NewWriter(&body)
	part, err := form.CreateFormFile("photo", "me.jpg")
	if err != nil {
		t.Fatal(err)
	}
	if err := jpeg.Encode(part, image.NewRGBA(image.Rect(0, 0, 40, 40)), nil); err != nil {
		t.Fatal(err)
	}
	form.Close()
	r := httptest.NewRequest(http.MethodPut, "/", &body)
	r.Header.Set("Content-Type", form.FormDataContentType())
	r = r.WithContext(httpx.WithIdentity(r.Context(), httpx.Identity{UserID: user}))
	w := httptest.NewRecorder()
	httpx.Handler(h.setPhoto).ServeHTTP(w, r)
	var u User
	if err := json.Unmarshal(w.Body.Bytes(), &u); err != nil || u.Photo == nil {
		t.Fatalf("HTTP %d %s", w.Code, w.Body)
	}
	return u
}

func seePhoto(h *Handler, name string) int {
	r := httptest.NewRequest(http.MethodGet, "/", nil)
	r.SetPathValue("name", name)
	w := httptest.NewRecorder()
	httpx.Handler(h.photo).ServeHTTP(w, r)
	return w.Code
}

func TestClosingAnAccount(t *testing.T) {
	pool := dbtest.New(t)
	p := &papers{}
	h := NewHandler(pool, files.Dir(t.TempDir()), p)
	trip, driver := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	b := dbtest.AddBooking(t, pool, trip, "confirmed")
	first := *upload(t, h, b.PassengerID).Photo
	second := *upload(t, h, b.PassengerID).Photo
	if seePhoto(h, first) != http.StatusNotFound || seePhoto(h, second) != http.StatusOK || seePhoto(h, "../x") != http.StatusNotFound {
		t.Fatal("an old photo should go and the new one stay")
	}
	for who, id := range map[string]string{"rider with a seat": b.PassengerID, "driver with a trip": driver} {
		if w := call(h.closeAccount, id, ""); w.Code != http.StatusConflict {
			t.Fatalf("%s: HTTP %d, want 409", who, w.Code)
		}
	}
	ctx := context.Background()
	if _, err := pool.Exec(ctx, `UPDATE bookings SET status = 'cancelled' WHERE id = $1`, b.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO transfers (kind, user_id, booking_id, amount_kobo, reference, status) VALUES ('refund', $1, $2, 100, 'r1', 'ready')`, b.PassengerID, b.ID); err != nil {
		t.Fatal(err)
	}
	if w := call(h.closeAccount, b.PassengerID, ""); w.Code != http.StatusConflict {
		t.Fatalf("owed money: HTTP %d, want 409", w.Code)
	}
	if _, err := pool.Exec(ctx, `UPDATE transfers SET status = 'sent'`); err != nil {
		t.Fatal(err)
	}
	// What an admin did about them stays in the log, and must not stop them leaving.
	if _, err := pool.Exec(ctx, `INSERT INTO activity (admin_id, action, person_id, about, booking_id) VALUES ($1, 'booking.cancelled', $2, ARRAY[$2::uuid], $3)`, driver, b.PassengerID, b.ID); err != nil {
		t.Fatal(err)
	}
	if w := call(h.closeAccount, b.PassengerID, ""); w.Code != http.StatusNoContent {
		t.Fatalf("close: HTTP %d %s", w.Code, w.Body)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM users WHERE deleted_at IS NOT NULL AND full_name = 'Deleted account' AND phone IS NULL AND photo IS NULL`); n != 1 {
		t.Fatal("their details are still there")
	}
	if !p.removed || seePhoto(h, second) != http.StatusNotFound {
		t.Fatal("their files are still there")
	}
}
