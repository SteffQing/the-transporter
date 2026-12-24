package auth

import (
	"net/http"
	"strconv"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct {
	svc      *Service
	passkeys *Passkeys
}

func NewHandler(svc *Service, passkeys *Passkeys) *Handler { return &Handler{svc, passkeys} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("POST /v1/auth/otp/request", httpx.Handler(h.requestOTP))
	mux.Handle("POST /v1/auth/otp/verify", httpx.Handler(h.verifyOTP))
	mux.Handle("POST /v1/auth/refresh", httpx.Handler(h.refresh))
	mux.Handle("POST /v1/auth/logout", httpx.Handler(h.logout))

	// Changing the sign-in email: a code goes to the new address first.
	mux.Handle("POST /v1/me/email", g.User(httpx.Handler(h.emailChangeRequest)))
	mux.Handle("POST /v1/me/email/confirm", g.User(httpx.Handler(h.emailChangeConfirm)))

	// Passkeys: the main sign-in once a user has added one.
	mux.Handle("POST /v1/auth/passkeys/login/begin", httpx.Handler(h.passkeyLoginBegin))
	mux.Handle("POST /v1/auth/passkeys/login/finish", httpx.Handler(h.passkeyLoginFinish))
	mux.Handle("POST /v1/auth/passkeys/register/begin", g.User(httpx.Handler(h.passkeyRegisterBegin)))
	mux.Handle("POST /v1/auth/passkeys/register/finish", g.User(httpx.Handler(h.passkeyRegisterFinish)))
	mux.Handle("GET /v1/auth/passkeys", g.User(httpx.Handler(h.passkeyList)))
	mux.Handle("DELETE /v1/auth/passkeys/{id}", g.User(httpx.Handler(h.passkeyDelete)))
}

func (h *Handler) requestOTP(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Email string `json:"email"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := h.svc.RequestOTP(r.Context(), in.Email); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusAccepted, map[string]string{"status": "sent"})
}

func (h *Handler) verifyOTP(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Email string `json:"email"`
		Code  string `json:"code"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	sess, err := h.svc.VerifyOTP(r.Context(), in.Email, in.Code)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, sess)
}

func (h *Handler) emailChangeRequest(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Email string `json:"email"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := h.svc.RequestEmailChange(r.Context(), httpx.Caller(r.Context()).UserID, in.Email); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusAccepted, map[string]string{"status": "code sent"})
}

func (h *Handler) emailChangeConfirm(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Email string `json:"email"`
		Code  string `json:"code"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	email, err := h.svc.ConfirmEmailChange(r.Context(), httpx.Caller(r.Context()).UserID, in.Email, in.Code)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"email": email})
}

type refreshIn struct {
	RefreshToken string `json:"refresh_token"`
}

func (h *Handler) refresh(w http.ResponseWriter, r *http.Request) error {
	var in refreshIn
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	sess, err := h.svc.Refresh(r.Context(), in.RefreshToken)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, sess)
}

func (h *Handler) logout(w http.ResponseWriter, r *http.Request) error {
	var in refreshIn
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := h.svc.Logout(r.Context(), in.RefreshToken); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusNoContent, nil)
}

// ---------- passkeys ----------
// The finish endpoints take the browser/Android credential JSON as the raw
// body, exactly as the platform produced it; extra values go in the query.

func (h *Handler) passkeyLoginBegin(w http.ResponseWriter, r *http.Request) error {
	id, options, err := h.passkeys.BeginLogin()
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"ceremony_id": id, "options": options})
}

func (h *Handler) passkeyLoginFinish(w http.ResponseWriter, r *http.Request) error {
	sess, err := h.passkeys.FinishLogin(r.Context(), r.URL.Query().Get("ceremony_id"), http.MaxBytesReader(w, r.Body, 64<<10))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, sess)
}

func (h *Handler) passkeyRegisterBegin(w http.ResponseWriter, r *http.Request) error {
	options, err := h.passkeys.BeginRegister(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"options": options})
}

func (h *Handler) passkeyRegisterFinish(w http.ResponseWriter, r *http.Request) error {
	name := strings.TrimSpace(r.URL.Query().Get("name"))
	if len(name) > 60 {
		name = name[:60]
	}
	info, err := h.passkeys.FinishRegister(r.Context(), httpx.Caller(r.Context()).UserID, name, http.MaxBytesReader(w, r.Body, 64<<10))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, info)
}

func (h *Handler) passkeyList(w http.ResponseWriter, r *http.Request) error {
	ps, err := h.passkeys.List(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"passkeys": ps})
}

func (h *Handler) passkeyDelete(w http.ResponseWriter, r *http.Request) error {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return httpx.BadRequest("invalid id")
	}
	if err := h.passkeys.Delete(r.Context(), httpx.Caller(r.Context()).UserID, id); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusNoContent, nil)
}
