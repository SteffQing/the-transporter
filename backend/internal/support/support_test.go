package support

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mail"
)

type sent struct{ to []string }

func (s *sent) Send(user, event string, _ any) { s.to = append(s.to, user+" "+event) }

func call(h httpx.Handler, userID, id, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(http.MethodPost, "/", strings.NewReader(body))
	r.SetPathValue("id", id)
	r = r.WithContext(httpx.WithIdentity(r.Context(), httpx.Identity{UserID: userID}))
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestAConversationAboutARide(t *testing.T) {
	pool := dbtest.New(t)
	n := &sent{}
	h := NewHandler(pool, n, mail.LogSender{}, "", "")
	trip, driver := dbtest.Trip(t, pool, "completed", time.Now().Add(-3*time.Hour))
	b := dbtest.AddBooking(t, pool, trip, "completed")
	stranger, admin := dbtest.User(t, pool, "Ola Other"), dbtest.User(t, pool, "Ade Admin")
	if _, err := pool.Exec(context.Background(), `UPDATE users SET role = 'admin' WHERE id = $1`, admin); err != nil {
		t.Fatal(err)
	}

	if w := call(h.open, stranger, "", `{"booking_id":"`+b.ID+`","text":"hi"}`); w.Code != http.StatusNotFound {
		t.Fatalf("someone else's booking: HTTP %d, want 404", w.Code)
	}
	w := call(h.open, b.PassengerID, "", `{"booking_id":"`+b.ID+`","text":" I left my bag "}`)
	var got struct {
		Case     Case      `json:"case"`
		Messages []Message `json:"messages"`
	}
	if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil || w.Code != http.StatusCreated {
		t.Fatalf("open: HTTP %d %s", w.Code, w.Body)
	}
	if got.Case.About == nil || *got.Case.About != "Lokoja Main Market to Ganaja Junction" || got.Messages[0].Body != "I left my bag" {
		t.Fatalf("case = %+v, messages = %+v", got.Case, got.Messages)
	}
	id := strconv.FormatInt(got.Case.ID, 10)
	for name, f := range map[string]httpx.Handler{"read": h.one, "write": h.write} {
		if w := call(f, stranger, id, `{"text":"x"}`); w.Code != http.StatusNotFound {
			t.Fatalf("%s by a stranger: HTTP %d, want 404", name, w.Code)
		}
	}
	// A second message before we answer is not a second alert.
	if w := call(h.write, b.PassengerID, id, `{"text":"It is blue"}`); w.Code != http.StatusOK {
		t.Fatalf("write: HTTP %d %s", w.Code, w.Body)
	}
	if len(n.to) != 1 || n.to[0] != admin+" support.waiting" {
		t.Fatalf("team told %v, want once", n.to)
	}
	n.to = nil
	if w := call(h.close, admin, id, ""); w.Code != http.StatusNoContent {
		t.Fatalf("close: HTTP %d %s", w.Code, w.Body)
	}
	if w := call(h.answer, admin, id, `{"text":"We found it"}`); w.Code != http.StatusOK || !strings.Contains(w.Body.String(), `"status":"open"`) {
		t.Fatalf("answer: HTTP %d %s", w.Code, w.Body)
	}
	if len(n.to) != 1 || n.to[0] != b.PassengerID+" support.replied" {
		t.Fatalf("told %v", n.to)
	}
	if w := call(h.open, driver, "", `{"trip_id":"`+trip+`","text":"About my trip"}`); w.Code != http.StatusCreated {
		t.Fatalf("driver: HTTP %d %s", w.Code, w.Body)
	}
	if w := call(h.queue, admin, "", ""); w.Code != http.StatusOK || strings.Index(w.Body.String(), "About my trip") > strings.Index(w.Body.String(), "We found it") {
		t.Fatalf("waiting cases should come first: %s", w.Body)
	}
	if w := call(h.open, driver, "", `{"text":"  "}`); w.Code != http.StatusBadRequest {
		t.Fatalf("empty: HTTP %d, want 400", w.Code)
	}
}
