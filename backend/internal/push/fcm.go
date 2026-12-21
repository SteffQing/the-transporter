package push

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"strings"
	"sync"
	"time"

	"github.com/golang-jwt/jwt/v5"
)

// errDeadToken means the phone uninstalled the app or its token was replaced.
var errDeadToken = errors.New("token no longer registered")

const fcmScope = "https://www.googleapis.com/auth/firebase.messaging"

// FCM sends through Firebase Cloud Messaging's HTTP v1 API.
type FCM struct {
	project, email, tokenURL string
	key                      any
	baseURL                  string
	client                   *http.Client

	mu      sync.Mutex
	access  string
	expires time.Time
}

// NewFCM reads a Firebase service account: the JSON itself, the same in
// base64, or the path of the file. Blank gives nil: push is off.
func NewFCM(account string) (*FCM, error) {
	account = strings.TrimSpace(account)
	if account == "" {
		return nil, nil
	}
	raw := []byte(account)
	if !strings.HasPrefix(account, "{") {
		if strings.HasSuffix(account, ".json") {
			b, err := os.ReadFile(account)
			if err != nil {
				return nil, fmt.Errorf("read the service account file: %w", err)
			}
			raw = b
		} else {
			b, err := base64.StdEncoding.DecodeString(account)
			if err != nil {
				return nil, errors.New("it should be the service account JSON, its base64, or the path of the .json file")
			}
			raw = b
		}
	}
	var sa struct {
		ProjectID   string `json:"project_id"`
		ClientEmail string `json:"client_email"`
		PrivateKey  string `json:"private_key"`
		TokenURI    string `json:"token_uri"`
	}
	if err := json.Unmarshal(raw, &sa); err != nil {
		return nil, errors.New("the service account isn't valid JSON") // never echo it: it holds a private key
	}
	if sa.ProjectID == "" || sa.ClientEmail == "" || sa.PrivateKey == "" {
		return nil, errors.New("this isn't a service account key (google-services.json is a different file)")
	}
	key, err := jwt.ParseRSAPrivateKeyFromPEM([]byte(sa.PrivateKey))
	if err != nil {
		return nil, errors.New("the service account's private key can't be read")
	}
	if sa.TokenURI == "" {
		sa.TokenURI = "https://oauth2.googleapis.com/token"
	}
	return &FCM{project: sa.ProjectID, email: sa.ClientEmail, tokenURL: sa.TokenURI, key: key,
		baseURL: "https://fcm.googleapis.com", client: &http.Client{Timeout: 10 * time.Second}}, nil
}

// token returns a cached OAuth token, fetching a new one shortly before it ends.
func (f *FCM) token(ctx context.Context) (string, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.access != "" && time.Now().Before(f.expires) {
		return f.access, nil
	}
	now := time.Now()
	assertion, err := jwt.NewWithClaims(jwt.SigningMethodRS256, jwt.MapClaims{
		"iss": f.email, "scope": fcmScope, "aud": f.tokenURL, "iat": now.Unix(), "exp": now.Add(time.Hour).Unix(),
	}).SignedString(f.key)
	if err != nil {
		return "", err
	}
	form := url.Values{"grant_type": {"urn:ietf:params:oauth:grant-type:jwt-bearer"}, "assertion": {assertion}}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, f.tokenURL, strings.NewReader(form.Encode()))
	if err != nil {
		return "", err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	res, err := f.client.Do(req)
	if err != nil {
		return "", err
	}
	defer res.Body.Close()
	var out struct {
		AccessToken string `json:"access_token"`
		ExpiresIn   int    `json:"expires_in"`
	}
	if err := json.NewDecoder(io.LimitReader(res.Body, 1<<16)).Decode(&out); err != nil || res.StatusCode != http.StatusOK || out.AccessToken == "" {
		return "", fmt.Errorf("google refused the service account (HTTP %d)", res.StatusCode)
	}
	f.access, f.expires = out.AccessToken, now.Add(time.Duration(out.ExpiresIn)*time.Second-5*time.Minute)
	return f.access, nil
}

func (f *FCM) forgetToken() {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.access = ""
}

// Message is one notification for one phone.
type Message struct {
	Title, Body, Channel string
	Data                 map[string]string
	// Web is for browsers of the admin site. Path is the page a tap opens.
	Web  bool
	Path string
}

// payload is what Firebase gets. A browser gets data only: the site's own
// service worker (web/admin/public/sw.js) shows it, and Path replaces an older
// alert for the same page instead of piling up.
func (m Message) payload(device string) map[string]any {
	if m.Web {
		return map[string]any{
			"token":   device,
			"data":    map[string]string{"title": m.Title, "body": m.Body, "path": m.Path},
			"webpush": map[string]any{"headers": map[string]string{"Urgency": "high", "TTL": "86400"}},
		}
	}
	return map[string]any{
		"token":        device,
		"notification": map[string]string{"title": m.Title, "body": m.Body},
		"data":         m.Data,
		"android": map[string]any{
			"priority":     "HIGH",
			"notification": map[string]string{"channel_id": m.Channel},
		},
	}
}

// Send delivers to one phone. It tries once more when Google is busy or the
// OAuth token was refused.
func (f *FCM) Send(ctx context.Context, device string, m Message) error {
	body, err := json.Marshal(map[string]any{"message": m.payload(device)})
	if err != nil {
		return err
	}
	for attempt := 0; ; attempt++ {
		again, err := f.post(ctx, body)
		if err == nil || !again || attempt == 1 {
			return err
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(retryWait):
		}
	}
}

var retryWait = time.Second

func (f *FCM) post(ctx context.Context, body []byte) (again bool, err error) {
	access, err := f.token(ctx)
	if err != nil {
		return false, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, f.baseURL+"/v1/projects/"+url.PathEscape(f.project)+"/messages:send", bytes.NewReader(body))
	if err != nil {
		return false, err
	}
	req.Header.Set("Authorization", "Bearer "+access)
	req.Header.Set("Content-Type", "application/json")
	res, err := f.client.Do(req)
	if err != nil {
		return true, err
	}
	defer res.Body.Close()
	if res.StatusCode == http.StatusOK {
		return false, nil
	}
	var out struct {
		Error struct {
			Status  string `json:"status"`
			Details []struct {
				ErrorCode string `json:"errorCode"`
			} `json:"details"`
		} `json:"error"`
	}
	_ = json.NewDecoder(io.LimitReader(res.Body, 1<<16)).Decode(&out)
	for _, d := range out.Error.Details {
		if d.ErrorCode == "UNREGISTERED" {
			return false, errDeadToken
		}
	}
	if res.StatusCode == http.StatusUnauthorized {
		f.forgetToken()
	}
	again = res.StatusCode == http.StatusUnauthorized || res.StatusCode == http.StatusTooManyRequests || res.StatusCode >= 500
	return again, fmt.Errorf("firebase answered HTTP %d %s", res.StatusCode, out.Error.Status)
}
