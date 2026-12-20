package geo

import (
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestGooglePlacesSearchUsesFieldMaskAndReturnsCoordinates(t *testing.T) {
	var key, mask, body string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		key, mask = r.Header.Get("X-Goog-Api-Key"), r.Header.Get("X-Goog-FieldMask")
		buf := make([]byte, r.ContentLength)
		_, _ = r.Body.Read(buf)
		body = string(buf)
		w.Header().Set("Content-Type", "application/json")
		_, _ = fmt.Fprint(w, `{"places":[{"displayName":{"text":"Federal University of Technology Minna"},"formattedAddress":"Gidan Kwano, Minna, Niger, Nigeria","location":{"latitude":9.52,"longitude":6.45},"types":["university"]}]}`)
	}))
	defer srv.Close()
	p := NewGooglePlaces("test-key")
	p.Client = srv.Client()
	// Point the provider at the test server without exposing a production URL in tests.
	original := googlePlacesURL
	googlePlacesURL = srv.URL
	defer func(){ googlePlacesURL = original }()
	got, err := p.Search(context.Background(), "FUT Minna", 8, nil, nil)
	if err != nil { t.Fatal(err) }
	if key != "test-key" || !strings.Contains(mask, "places.location") || !strings.Contains(body, "FUT Minna") {
		t.Fatalf("headers/body: key=%q mask=%q body=%q", key, mask, body)
	}
	if len(got)!=1 || got[0].Name!="Federal University of Technology Minna" || got[0].Lat!=9.52 || got[0].Lng!=6.45 || got[0].Kind!="School" {
		t.Fatalf("places = %+v", got)
	}
}
