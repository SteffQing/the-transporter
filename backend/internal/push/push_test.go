package push

import (
	"context"
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"encoding/pem"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// fakeGoogle is the OAuth and FCM endpoints in one.
type fakeGoogle struct {
	*httptest.Server
	mu     sync.Mutex
	logins int
	sent   []map[string]any
	answer func(device string) (int, string)
}

func newFakeGoogle(t *testing.T) *fakeGoogle {
	g := &fakeGoogle{answer: func(string) (int, string) { return 200, `{"name":"ok"}` }}
	g.Server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		g.mu.Lock()
		defer g.mu.Unlock()
		if r.URL.Path == "/token" {
			g.logins++
			_, _ = w.Write([]byte(`{"access_token":"tok","expires_in":3600}`))
			return
		}
		if r.URL.Path != "/v1/projects/demo/messages:send" || r.Header.Get("Authorization") != "Bearer tok" {
			w.WriteHeader(http.StatusForbidden)
			return
		}
		var in struct {
			Message map[string]any `json:"message"`
		}
		_ = json.NewDecoder(r.Body).Decode(&in)
		g.sent = append(g.sent, in.Message)
		code, body := g.answer(in.Message["token"].(string))
		w.WriteHeader(code)
		_, _ = w.Write([]byte(body))
	}))
	t.Cleanup(g.Close)
	return g
}

func (g *fakeGoogle) count() int {
	g.mu.Lock()
	defer g.mu.Unlock()
	return len(g.sent)
}

// account is a made-up service account whose key exists only in this test.
func account(t *testing.T, g *fakeGoogle) string {
	t.Helper()
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatal(err)
	}
	b, _ := json.Marshal(map[string]string{
		"project_id": "demo", "client_email": "push@demo.test", "token_uri": g.URL + "/token",
		"private_key": string(pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: x509.MarshalPKCS1PrivateKey(key)})),
	})
	return string(b)
}

func sender(t *testing.T, g *fakeGoogle) *FCM {
	t.Helper()
	retryWait = time.Millisecond
	f, err := NewFCM(base64.StdEncoding.EncodeToString([]byte(account(t, g))))
	if err != nil {
		t.Fatal(err)
	}
	f.baseURL = g.URL
	return f
}

func TestNewFCM(t *testing.T) {
	if f, err := NewFCM("  "); f != nil || err != nil {
		t.Fatalf("blank = %v, %v; want push off without an error", f, err)
	}
	for _, bad := range []string{"not base64!", `{"project_info":{"project_id":"x"}}`, "/no/such/file.json"} {
		if _, err := NewFCM(bad); err == nil {
			t.Errorf("%q was accepted", bad)
		}
	}
	secret := `{"project_id":"p","client_email":"e","private_key":"SECRET"}`
	if _, err := NewFCM(secret); err == nil || strings.Contains(err.Error(), "SECRET") {
		t.Errorf("bad key error = %v; want one that doesn't repeat the key", err)
	}
}

func TestSendLogsInOnceAndRetriesABusyServer(t *testing.T) {
	g := newFakeGoogle(t)
	f := sender(t, g)
	tries := 0
	g.answer = func(string) (int, string) {
		if tries++; tries == 1 {
			return 503, `{}`
		}
		return 200, `{}`
	}
	m := Message{Title: "Hi", Body: "There", Channel: "trips", Data: map[string]string{"type": "trip.started"}}
	for range 2 {
		if err := f.Send(context.Background(), "phone", m); err != nil {
			t.Fatal(err)
		}
	}
	if g.logins != 1 || len(g.sent) != 3 {
		t.Fatalf("%d logins and %d sends, want 1 and 3", g.logins, len(g.sent))
	}
	android := g.sent[0]["android"].(map[string]any)
	if android["priority"] != "HIGH" || android["notification"].(map[string]any)["channel_id"] != "trips" {
		t.Fatalf("android = %v", android)
	}
	g.answer = func(string) (int, string) {
		return 404, `{"error":{"status":"NOT_FOUND","details":[{"errorCode":"UNREGISTERED"}]}}`
	}
	if err := f.Send(context.Background(), "phone", m); !errors.Is(err, errDeadToken) {
		t.Fatalf("dead phone: %v", err)
	}
}

type live struct {
	mu     sync.Mutex
	events []string
}

func (l *live) Send(_, event string, _ any) {
	l.mu.Lock()
	defer l.mu.Unlock()
	l.events = append(l.events, event)
}

func TestPushOffStillTellsOpenApps(t *testing.T) {
	l := &live{}
	s := New(nil, l, nil)
	s.Run(context.Background())
	s.Send("u", "booking.approved", nil)
	if len(l.events) != 1 || len(s.jobs) != 0 {
		t.Fatalf("live %v, queued %d", l.events, len(s.jobs))
	}
}

func TestLocationIsNeverPushed_andAFullQueueNeverBlocks(t *testing.T) {
	g := newFakeGoogle(t)
	s := New(nil, &live{}, sender(t, g)) // no workers: nothing drains the queue
	s.Send("u", "trip.location", map[string]any{"trip_id": "t", "lat": 1.0})
	if len(s.jobs) != 0 {
		t.Fatal("a location was queued for push")
	}
	for range waiting + 10 {
		s.Send("u", "trip.started", map[string]string{"trip_id": "t"})
	}
	if len(s.jobs) != waiting {
		t.Fatalf("%d queued, want %d", len(s.jobs), waiting)
	}
}

func TestDeliversToEveryPhone_andForgetsDeadOnes(t *testing.T) {
	pool := dbtest.New(t)
	g := newFakeGoogle(t)
	s := New(pool, &live{}, sender(t, g))
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	user, other := dbtest.User(t, pool, "Pat Passenger"), dbtest.User(t, pool, "Ola Other")
	for token, owner := range map[string]string{"good": user, "dead": user, "elsewhere": other} {
		if _, err := pool.Exec(ctx, `INSERT INTO device_tokens (token, user_id) VALUES ($1, $2)`, token, owner); err != nil {
			t.Fatal(err)
		}
	}
	g.answer = func(device string) (int, string) {
		if device == "dead" {
			return 404, `{"error":{"details":[{"errorCode":"UNREGISTERED"}]}}`
		}
		return 200, `{}`
	}
	s.Run(ctx)
	s.Send(user, "booking.approved", map[string]any{"booking_id": "b1", "pay_by": time.Now()})
	left := func() int { return dbtest.One[int](t, pool, `SELECT count(*) FROM device_tokens WHERE token = 'dead'`) }
	for deadline := time.Now().Add(5 * time.Second); (g.count() < 2 || left() > 0) && time.Now().Before(deadline); {
		time.Sleep(10 * time.Millisecond)
	}
	if g.count() != 2 || left() != 0 {
		t.Fatalf("%d sent, dead phone kept: %d; want 2 sent and it gone", g.count(), left())
	}
	data := g.sent[0]["data"].(map[string]any)
	if kept := dbtest.One[int](t, pool, `SELECT count(*) FROM notifications WHERE type = 'booking.approved' AND booking_id = 'b1' AND trip_id IS NULL AND read_at IS NULL`); kept != 1 {
		t.Fatalf("%d saved for the bell, want 1", kept)
	}
	if data["type"] != "booking.approved" || data["booking_id"] != "b1" || data["pay_by"] != nil {
		t.Fatalf("data = %v", data)
	}
}

// The bell must work on a server with no Firebase key.
func TestSavedForTheBellWithPushOff(t *testing.T) {
	pool := dbtest.New(t)
	s := New(pool, &live{}, nil)
	user := dbtest.User(t, pool, "Pat Passenger")
	s.deliver(context.Background(), job{user, Message{Title: "T", Body: "B", Data: map[string]string{"type": "trip.started", "trip_id": "t1"}}})
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM notifications WHERE trip_id = 't1'`); n != 1 {
		t.Fatalf("%d saved, want 1", n)
	}
}

// Alerts for admins go to their browsers only, and trip news to phones only.
func TestBrowsersAndPhonesGetTheirOwn(t *testing.T) {
	pool := dbtest.New(t)
	g := newFakeGoogle(t)
	s := New(pool, &live{}, sender(t, g))
	ctx := context.Background()
	user := dbtest.User(t, pool, "Ada Admin")
	add := func(token, platform string) int {
		r := httptest.NewRequest(http.MethodPost, "/", strings.NewReader(`{"token":"`+token+`","platform":"`+platform+`"}`))
		w := httptest.NewRecorder()
		httpx.Handler(s.addDevice).ServeHTTP(w, r.WithContext(httpx.WithIdentity(r.Context(), httpx.Identity{UserID: user})))
		return w.Code
	}
	if a, b, c := add("phone", "android"), add("browser", "web"), add("x", "ios"); a != 204 || b != 204 || c != 400 {
		t.Fatalf("adding devices: %d %d %d", a, b, c)
	}
	s.Alert([]string{user}, "A check is waiting", "Open it.", "/checks")
	s.deliver(ctx, <-s.jobs)
	s.Send(user, "trip.started", map[string]string{"trip_id": "t"})
	s.deliver(ctx, <-s.jobs)
	if g.count() != 2 || g.sent[0]["token"] != "browser" || g.sent[1]["token"] != "phone" {
		t.Fatalf("sent = %v", g.sent)
	}
	web := g.sent[0]
	if web["notification"] != nil || web["data"].(map[string]any)["path"] != "/checks" {
		t.Fatalf("a browser got %v", web)
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM notifications`); n != 1 {
		t.Fatalf("%d behind the bell, want only the trip", n)
	}
}
