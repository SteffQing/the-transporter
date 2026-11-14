package auth

import (
	"net/http"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux) {
	mux.Handle("POST /v1/auth/otp/request", httpx.Handler(h.requestOTP))
	mux.Handle("POST /v1/auth/otp/verify", httpx.Handler(h.verifyOTP))
	mux.Handle("POST /v1/auth/refresh", httpx.Handler(h.refresh))
	mux.Handle("POST /v1/auth/logout", httpx.Handler(h.logout))

	// Passkeys (WebAuthn) are the planned main sign-in. Email OTP stays for
	// sign-up and account recovery.
	notYet := httpx.Handler(func(w http.ResponseWriter, r *http.Request) error {
		return httpx.JSON(w, http.StatusNotImplemented, map[string]string{"error": "passkeys are coming soon"})
	})
	mux.Handle("POST /v1/auth/passkeys/register/begin", notYet)
	mux.Handle("POST /v1/auth/passkeys/register/finish", notYet)
	mux.Handle("POST /v1/auth/passkeys/login/begin", notYet)
	mux.Handle("POST /v1/auth/passkeys/login/finish", notYet)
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
