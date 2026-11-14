// Package realtime keeps one WebSocket per signed-in app and pushes events
// to users (trip offers, status changes, driver location). Drivers also send
// their location pings up this socket.
package realtime

import (
	"context"
	"encoding/json"
	"log/slog"
	"net/http"
	"strings"
	"sync"
	"time"

	"github.com/coder/websocket"
	"github.com/coder/websocket/wsjson"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Event is what the server sends down the socket.
type Event struct {
	Type string `json:"type"`
	Data any    `json:"data,omitempty"`
}

// Inbound is what apps send up the socket.
type Inbound struct {
	Type string  `json:"type"` // "location"
	Lat  float64 `json:"lat"`
	Lng  float64 `json:"lng"`
}

// OnMessage is called for every inbound message.
type OnMessage func(ctx context.Context, from httpx.Identity, msg Inbound)

type client struct {
	send chan Event
}

type Hub struct {
	mu        sync.RWMutex
	clients   map[string]map[*client]bool // userID -> open sockets
	onMessage OnMessage
	origins   []string
}

// NewHub takes the browser origins allowed to open sockets (the web app).
// Native apps send no Origin header and are always allowed.
func NewHub(allowedOrigins []string) *Hub {
	var hosts []string
	for _, o := range allowedOrigins {
		o = strings.TrimPrefix(strings.TrimPrefix(o, "https://"), "http://")
		hosts = append(hosts, o)
	}
	return &Hub{clients: map[string]map[*client]bool{}, origins: hosts}
}

// OnInbound sets the handler for inbound messages. Call before serving.
func (h *Hub) OnInbound(fn OnMessage) { h.onMessage = fn }

// Send delivers an event to every open socket of a user. It never blocks:
// a client too slow to keep up misses events and re-syncs over REST.
func (h *Hub) Send(userID, eventType string, data any) {
	h.mu.RLock()
	defer h.mu.RUnlock()
	for c := range h.clients[userID] {
		select {
		case c.send <- Event{Type: eventType, Data: data}:
		default:
		}
	}
}

// Serve upgrades the request. Mount it behind auth middleware.
func (h *Hub) Serve(w http.ResponseWriter, r *http.Request) {
	id := httpx.Caller(r.Context())
	conn, err := websocket.Accept(w, r, &websocket.AcceptOptions{OriginPatterns: h.origins})
	if err != nil {
		return
	}
	defer conn.CloseNow()

	c := &client{send: make(chan Event, 16)}
	h.add(id.UserID, c)
	defer h.remove(id.UserID, c)

	ctx, cancel := context.WithCancel(r.Context())
	defer cancel()
	go h.writeLoop(ctx, conn, c)

	for {
		var msg Inbound
		if err := wsjson.Read(ctx, conn, &msg); err != nil {
			if websocket.CloseStatus(err) == -1 && ctx.Err() == nil {
				slog.Debug("ws read ended", "user", id.UserID, "err", err)
			}
			return
		}
		if h.onMessage != nil {
			h.onMessage(ctx, id, msg)
		}
	}
}

func (h *Hub) writeLoop(ctx context.Context, conn *websocket.Conn, c *client) {
	ping := time.NewTicker(25 * time.Second)
	defer ping.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case ev := <-c.send:
			wctx, cancel := context.WithTimeout(ctx, 5*time.Second)
			err := wsjson.Write(wctx, conn, ev)
			cancel()
			if err != nil {
				return
			}
		case <-ping.C:
			// Keeps mobile network NATs from dropping idle sockets.
			wctx, cancel := context.WithTimeout(ctx, 5*time.Second)
			err := conn.Ping(wctx)
			cancel()
			if err != nil {
				return
			}
		}
	}
}

func (h *Hub) add(userID string, c *client) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if h.clients[userID] == nil {
		h.clients[userID] = map[*client]bool{}
	}
	h.clients[userID][c] = true
}

func (h *Hub) remove(userID string, c *client) {
	h.mu.Lock()
	defer h.mu.Unlock()
	delete(h.clients[userID], c)
	if len(h.clients[userID]) == 0 {
		delete(h.clients, userID)
	}
}

// MarshalEvent is exposed for tests and for logging.
func MarshalEvent(ev Event) ([]byte, error) { return json.Marshal(ev) }
