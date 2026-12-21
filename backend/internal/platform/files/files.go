// Package files stores uploads: in a folder, or in any S3-compatible bucket
// (Neon Object Storage, Cloudflare R2, ...). Keys look like "12/selfie.jpg"
// and are made by us, never by the person uploading.
package files

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path"
	"path/filepath"
	"sort"
	"strings"
	"time"
)

var ErrNotFound = errors.New("file not found")

type Store interface {
	Put(ctx context.Context, key, contentType string, data []byte) error
	Get(ctx context.Context, key string) (io.ReadCloser, error)
	// Delete is fine with a file that is already gone.
	Delete(ctx context.Context, key string) error
}

// Dir keeps files in a folder on this machine.
type Dir string

func (d Dir) Put(_ context.Context, key, _ string, data []byte) error {
	p := filepath.Join(string(d), filepath.FromSlash(key))
	if err := os.MkdirAll(filepath.Dir(p), 0o700); err != nil {
		return err
	}
	return os.WriteFile(p, data, 0o600)
}

func (d Dir) Get(_ context.Context, key string) (io.ReadCloser, error) {
	f, err := os.Open(filepath.Join(string(d), filepath.FromSlash(key)))
	if errors.Is(err, os.ErrNotExist) {
		return nil, ErrNotFound
	}
	return f, err
}

func (d Dir) Delete(_ context.Context, key string) error {
	p := filepath.Join(string(d), filepath.FromSlash(key))
	err := os.Remove(p)
	_ = os.Remove(filepath.Dir(p)) // only succeeds once its folder is empty
	if errors.Is(err, os.ErrNotExist) {
		return nil
	}
	return err
}

// S3 talks to a bucket with path-style URLs and SigV4, which is all we need
// of the protocol, so there is no SDK to carry.
type S3 struct {
	Endpoint, Region, Bucket, KeyID, Secret string
	Prefix                                  string // folder inside the bucket
	Client                                  *http.Client
}

func (s *S3) Put(ctx context.Context, key, contentType string, data []byte) error {
	res, err := s.do(ctx, http.MethodPut, key, contentType, data)
	if err != nil {
		return err
	}
	return finish(res, "put")
}

func (s *S3) Get(ctx context.Context, key string) (io.ReadCloser, error) {
	res, err := s.do(ctx, http.MethodGet, key, "", nil)
	if err != nil {
		return nil, err
	}
	if res.StatusCode == http.StatusOK {
		return res.Body, nil
	}
	if res.StatusCode == http.StatusNotFound {
		res.Body.Close()
		return nil, ErrNotFound
	}
	return nil, finish(res, "get")
}

func (s *S3) Delete(ctx context.Context, key string) error {
	res, err := s.do(ctx, http.MethodDelete, key, "", nil)
	if err != nil {
		return err
	}
	if res.StatusCode == http.StatusNotFound {
		res.Body.Close()
		return nil
	}
	return finish(res, "delete")
}

func finish(res *http.Response, what string) error {
	defer res.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(res.Body, 2048))
	if res.StatusCode >= 300 {
		return fmt.Errorf("bucket %s: HTTP %d: %s", what, res.StatusCode, strings.TrimSpace(string(body)))
	}
	return nil
}

func (s *S3) do(ctx context.Context, method, key, contentType string, data []byte) (*http.Response, error) {
	url := strings.TrimRight(s.Endpoint, "/") + "/" + path.Join(s.Bucket, s.Prefix, key)
	req, err := http.NewRequestWithContext(ctx, method, url, bytes.NewReader(data))
	if err != nil {
		return nil, err
	}
	if contentType != "" {
		req.Header.Set("Content-Type", contentType)
	}
	s.sign(req, data, time.Now())
	c := s.Client
	if c == nil {
		c = &http.Client{Timeout: 30 * time.Second}
	}
	return c.Do(req)
}

// sign adds AWS Signature Version 4, covering every header set so far.
func (s *S3) sign(req *http.Request, body []byte, at time.Time) {
	stamp := at.UTC().Format("20060102T150405Z")
	day := stamp[:8]
	sum := sha256.Sum256(body)
	hash := hex.EncodeToString(sum[:])
	req.Header.Set("X-Amz-Date", stamp)
	req.Header.Set("X-Amz-Content-Sha256", hash)

	headers := map[string]string{"host": req.URL.Host}
	for k, v := range req.Header {
		headers[strings.ToLower(k)] = strings.TrimSpace(strings.Join(v, ","))
	}
	names := make([]string, 0, len(headers))
	for k := range headers {
		names = append(names, k)
	}
	sort.Strings(names)
	var canon strings.Builder
	for _, k := range names {
		canon.WriteString(k + ":" + headers[k] + "\n")
	}
	signed := strings.Join(names, ";")
	request := strings.Join([]string{req.Method, req.URL.EscapedPath(), "", canon.String(), signed, hash}, "\n")
	reqSum := sha256.Sum256([]byte(request))
	scope := day + "/" + s.Region + "/s3/aws4_request"
	text := "AWS4-HMAC-SHA256\n" + stamp + "\n" + scope + "\n" + hex.EncodeToString(reqSum[:])

	key := []byte("AWS4" + s.Secret)
	for _, part := range []string{day, s.Region, "s3", "aws4_request"} {
		key = mac(key, part)
	}
	req.Header.Set("Authorization", fmt.Sprintf("AWS4-HMAC-SHA256 Credential=%s/%s, SignedHeaders=%s, Signature=%s",
		s.KeyID, scope, signed, hex.EncodeToString(mac(key, text))))
}

func mac(key []byte, text string) []byte {
	h := hmac.New(sha256.New, key)
	h.Write([]byte(text))
	return h.Sum(nil)
}
