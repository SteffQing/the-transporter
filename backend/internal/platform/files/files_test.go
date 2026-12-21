package files

import (
	"context"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"
)

// The worked example from Amazon's Signature Version 4 documentation.
func TestSignMatchesAmazonsExample(t *testing.T) {
	s := &S3{Region: "us-east-1", KeyID: "AKIAIOSFODNN7EXAMPLE", Secret: "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY"}
	req, _ := http.NewRequest(http.MethodGet, "https://examplebucket.s3.amazonaws.com/test.txt", nil)
	req.Header.Set("Range", "bytes=0-9")
	s.sign(req, nil, time.Date(2013, 5, 24, 0, 0, 0, 0, time.UTC))
	const want = "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"
	if got := req.Header.Get("Authorization"); !strings.HasSuffix(got, want) {
		t.Fatalf("got %s, want %s", got, want)
	}
}

func bucket(t *testing.T) *S3 {
	var mu sync.Mutex
	kept := map[string]string{}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		if !strings.HasPrefix(r.URL.Path, "/papers/verification/") {
			w.WriteHeader(http.StatusForbidden)
			return
		}
		switch r.Method {
		case http.MethodPut:
			b, _ := io.ReadAll(r.Body)
			kept[r.URL.Path] = string(b)
		case http.MethodGet:
			b, ok := kept[r.URL.Path]
			if !ok {
				w.WriteHeader(http.StatusNotFound)
				return
			}
			_, _ = io.WriteString(w, b)
		case http.MethodDelete:
			delete(kept, r.URL.Path)
			w.WriteHeader(http.StatusNoContent)
		}
	}))
	t.Cleanup(srv.Close)
	return &S3{Endpoint: srv.URL + "/", Region: "r", Bucket: "papers", KeyID: "k", Secret: "s", Prefix: "verification"}
}

func TestStoresKeepReadAndForget(t *testing.T) {
	ctx := context.Background()
	for name, s := range map[string]Store{"folder": Dir(t.TempDir()), "bucket": bucket(t)} {
		if err := s.Put(ctx, "12/selfie.jpg", "image/jpeg", []byte("face")); err != nil {
			t.Fatalf("%s: put: %v", name, err)
		}
		f, err := s.Get(ctx, "12/selfie.jpg")
		if err != nil {
			t.Fatalf("%s: get: %v", name, err)
		}
		b, _ := io.ReadAll(f)
		f.Close()
		if string(b) != "face" {
			t.Fatalf("%s: got %q", name, b)
		}
		for range 2 { // twice: already gone is fine
			if err := s.Delete(ctx, "12/selfie.jpg"); err != nil {
				t.Fatalf("%s: delete: %v", name, err)
			}
		}
		if _, err := s.Get(ctx, "12/selfie.jpg"); !errors.Is(err, ErrNotFound) {
			t.Fatalf("%s: after delete: %v", name, err)
		}
	}
}
