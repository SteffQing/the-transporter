package users

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

func call(h httpx.Handler, userID, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(http.MethodPost, "/", strings.NewReader(body))
	r = r.WithContext(httpx.WithIdentity(r.Context(), httpx.Identity{UserID: userID}))
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestImpactCountsFinishedRidesForBothSides(t *testing.T) {
	pool := dbtest.New(t)
	h := NewHandler(pool)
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
	h := NewHandler(pool)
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
