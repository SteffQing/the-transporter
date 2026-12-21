package verification

import (
	"io"
	"net/http"
	"strconv"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/verification", g.User(httpx.Handler(h.status)))
	mux.Handle("POST /v1/verification/nin/start", g.User(httpx.Handler(h.startNIN)))
	mux.Handle("POST /v1/verification/{kind}", g.User(httpx.Handler(h.submit)))
	// Called by the identity provider. Authenticity is its signature.
	mux.Handle("POST /v1/webhooks/identity", httpx.Handler(h.webhook))

	mux.Handle("GET /v1/admin/checks", g.Admin(httpx.Handler(h.queue)))
	mux.Handle("GET /v1/admin/checks/{id}/files/{name}", g.Admin(httpx.Handler(h.file)))
	mux.Handle("POST /v1/admin/checks/{id}/approve", g.Admin(httpx.Handler(h.decide(true))))
	mux.Handle("POST /v1/admin/checks/{id}/reject", g.Admin(httpx.Handler(h.decide(false))))
}

func (h *Handler) status(w http.ResponseWriter, r *http.Request) error {
	cs, err := h.svc.Status(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	// nin_method tells the app which screen to show: "hosted" opens the
	// partner's page, "upload" asks for the slip and a selfie.
	method := map[bool]string{true: "hosted", false: "upload"}[h.svc.HostedEnabled()]
	return httpx.JSON(w, http.StatusOK, map[string]any{"checks": cs, "nin_method": method})
}

// startNIN returns {url, expires_at}. Open the url in a browser tab; when it
// closes (or the redirect deep link fires), refresh GET /v1/verification.
func (h *Handler) startNIN(w http.ResponseWriter, r *http.Request) error {
	link, err := h.svc.StartNIN(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, link)
}

func (h *Handler) webhook(w http.ResponseWriter, r *http.Request) error {
	if err := h.svc.HandleWebhook(r); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "ok"})
}

// submit takes multipart/form-data: one part per required file, plus text fields.
func (h *Handler) submit(w http.ResponseWriter, r *http.Request) error {
	r.Body = http.MaxBytesReader(w, r.Body, 40<<20)
	if err := r.ParseMultipartForm(8 << 20); err != nil {
		return httpx.BadRequest("upload must be multipart/form-data under 40MB in total")
	}
	defer r.MultipartForm.RemoveAll()
	id := httpx.Caller(r.Context())
	c, err := h.svc.Submit(r.Context(), id.UserID, id.Role, r.PathValue("kind"), r.MultipartForm)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, c)
}

func (h *Handler) queue(w http.ResponseWriter, r *http.Request) error {
	q, err := h.svc.Queue(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"checks": q})
}

func (h *Handler) file(w http.ResponseWriter, r *http.Request) error {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return httpx.BadRequest("invalid id")
	}
	name := r.PathValue("name")
	f, err := h.svc.File(r.Context(), id, name)
	if err != nil {
		return err
	}
	defer f.Close()
	w.Header().Set("Cache-Control", "no-store") // identity documents never sit in a browser cache
	w.Header().Set("X-Content-Type-Options", "nosniff")
	for kind, ext := range fileTypes {
		if strings.HasSuffix(name, ext) {
			w.Header().Set("Content-Type", kind)
		}
	}
	_, _ = io.Copy(w, f) // a reviewer closing the page is not an error
	return nil
}

func (h *Handler) decide(approve bool) httpx.Handler {
	return func(w http.ResponseWriter, r *http.Request) error {
		id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
		if err != nil {
			return httpx.BadRequest("invalid id")
		}
		var in struct {
			Note string `json:"note"`
		}
		if r.ContentLength > 0 {
			if err := httpx.Decode(r, &in); err != nil {
				return err
			}
		}
		in.Note = strings.TrimSpace(in.Note)
		if !approve && in.Note == "" {
			return httpx.BadRequest("say why, so the person knows what to fix")
		}
		if err := h.svc.Decide(r.Context(), httpx.Caller(r.Context()).UserID, id, approve, in.Note); err != nil {
			return err
		}
		return httpx.JSON(w, http.StatusOK, map[string]bool{"approved": approve})
	}
}
