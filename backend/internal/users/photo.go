package users

import (
	"bytes"
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"image"
	"image/color"
	"image/jpeg"
	_ "image/png"
	"io"
	"log/slog"
	"net/http"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/files"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

const (
	maxUpload = 5 << 20
	maxPixels = 4096 // a side
	photoEdge = 512
)

func (h *Handler) setPhoto(w http.ResponseWriter, r *http.Request) error {
	r.Body = http.MaxBytesReader(w, r.Body, maxUpload+(1<<20))
	f, _, err := r.FormFile("photo")
	if err != nil {
		return httpx.BadRequest("choose a photo under 5MB")
	}
	defer f.Close()
	data, err := io.ReadAll(io.LimitReader(f, maxUpload+1))
	if err != nil {
		return err
	}
	if len(data) > maxUpload {
		return httpx.BadRequest("choose a photo under 5MB")
	}
	small, err := avatar(data)
	if err != nil {
		return httpx.BadRequest("we couldn't read that photo. Try another one")
	}
	raw := make([]byte, 16)
	if _, err := rand.Read(raw); err != nil {
		return err
	}
	name := hex.EncodeToString(raw)
	if err := h.photos.Put(r.Context(), name+".jpg", "image/jpeg", small); err != nil {
		return err
	}
	return h.swapPhoto(w, r, &name)
}

func (h *Handler) removePhoto(w http.ResponseWriter, r *http.Request) error {
	return h.swapPhoto(w, r, nil)
}

func (h *Handler) swapPhoto(w http.ResponseWriter, r *http.Request, name *string) error {
	id := httpx.Caller(r.Context()).UserID
	var old *string
	if err := h.pool.QueryRow(r.Context(), `WITH old AS (SELECT id, photo FROM users WHERE id = $1 FOR UPDATE)
		UPDATE users u SET photo = $2 FROM old WHERE u.id = old.id RETURNING old.photo`, id, name).Scan(&old); err != nil {
		if name != nil {
			h.dropPhoto(r.Context(), name)
		}
		return err
	}
	h.dropPhoto(r.Context(), old)
	u, err := h.get(r.Context(), id)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, u)
}

// dropPhoto finishes even if the request that asked has gone.
func (h *Handler) dropPhoto(ctx context.Context, name *string) {
	if name == nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), time.Minute)
	defer cancel()
	if err := h.photos.Delete(ctx, *name+".jpg"); err != nil {
		slog.Error("an old profile photo was not deleted", "err", err)
	}
}

// photo serves anyone signed in: riders need to see who is picking them up.
// Names can't be guessed, and a new photo gets a new name, so it can be cached.
func (h *Handler) photo(w http.ResponseWriter, r *http.Request) error {
	name := r.PathValue("name")
	if raw, err := hex.DecodeString(name); err != nil || len(raw) != 16 {
		return httpx.NotFound("photo not found")
	}
	f, err := h.photos.Get(r.Context(), name+".jpg")
	if errors.Is(err, files.ErrNotFound) {
		return httpx.NotFound("photo not found")
	}
	if err != nil {
		return err
	}
	defer f.Close()
	w.Header().Set("Content-Type", "image/jpeg")
	w.Header().Set("Cache-Control", "private, max-age=86400")
	_, _ = io.Copy(w, f)
	return nil
}

// avatar cuts the middle square and shrinks it. Drawing it again also drops
// anything hidden in the file, such as where the photo was taken.
func avatar(data []byte) ([]byte, error) {
	cfg, _, err := image.DecodeConfig(bytes.NewReader(data))
	if err != nil {
		return nil, err
	}
	if cfg.Width < 1 || cfg.Height < 1 || cfg.Width > maxPixels || cfg.Height > maxPixels {
		return nil, errors.New("too many pixels")
	}
	src, _, err := image.Decode(bytes.NewReader(data))
	if err != nil {
		return nil, err
	}
	b := src.Bounds()
	side := min(b.Dx(), b.Dy())
	x0, y0 := b.Min.X+(b.Dx()-side)/2, b.Min.Y+(b.Dy()-side)/2
	edge := min(side, photoEdge)
	dst := image.NewRGBA(image.Rect(0, 0, edge, edge))
	for y := range edge {
		for x := range edge {
			// The average of the source pixels this one covers.
			var r, g, bl, n uint32
			for sy := y0 + y*side/edge; sy < y0+(y+1)*side/edge; sy++ {
				for sx := x0 + x*side/edge; sx < x0+(x+1)*side/edge; sx++ {
					cr, cg, cb, _ := src.At(sx, sy).RGBA()
					r, g, bl, n = r+cr>>8, g+cg>>8, bl+cb>>8, n+1
				}
			}
			dst.SetRGBA(x, y, color.RGBA{uint8(r / n), uint8(g / n), uint8(bl / n), 255})
		}
	}
	var out bytes.Buffer
	if err := jpeg.Encode(&out, dst, &jpeg.Options{Quality: 82}); err != nil {
		return nil, err
	}
	return out.Bytes(), nil
}
