package geo

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
)

var googlePlacesURL = "https://places.googleapis.com/v1/places:searchText"

// googleGeocodeURL is the old Geocoding API, used for reverse lookups.
var googleGeocodeURL = "https://maps.googleapis.com/maps/api/geocode/json"

// GooglePlaces implements the Places API (New) using Text Search so each
// suggestion already has coordinates, matching Transporter's Place contract.
type GooglePlaces struct {
	APIKey string
	Client *http.Client
}

func (g *GooglePlaces) SinglePassSearch() bool { return true }

func NewGooglePlaces(apiKey string) *GooglePlaces {
	return &GooglePlaces{APIKey: strings.TrimSpace(apiKey), Client: &http.Client{Timeout: 6 * time.Second}}
}

type googleTextSearchResponse struct {
	Places []struct {
		DisplayName struct {
			Text string `json:"text"`
		} `json:"displayName"`
		FormattedAddress string `json:"formattedAddress"`
		Location         struct {
			Latitude  float64 `json:"latitude"`
			Longitude float64 `json:"longitude"`
		} `json:"location"`
		Types []string `json:"types"`
	} `json:"places"`
}

func (g *GooglePlaces) Search(ctx context.Context, q string, limit int, lat, lng *float64) ([]Place, error) {
	if g.APIKey == "" {
		return nil, breaker.NoKey("Google Places")
	}
	body := map[string]any{"textQuery": q, "pageSize": limit, "regionCode": "NG", "languageCode": "en"}
	// Destination searches are nationwide for inter-city trips; do not bias
	// results to the rider's current city.
	_ = lat
	_ = lng
	raw, _ := json.Marshal(body)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, googlePlacesURL, bytes.NewReader(raw))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Goog-Api-Key", g.APIKey)
	req.Header.Set("X-Goog-FieldMask", "places.displayName,places.formattedAddress,places.location,places.types")
	resp, err := g.Client.Do(req)
	if err != nil {
		return nil, breaker.StripURL(err)
	}
	defer resp.Body.Close()
	if err := breaker.FromHTTP("Google Places", resp); err != nil {
		return nil, err
	}
	var parsed googleTextSearchResponse
	if err := json.NewDecoder(resp.Body).Decode(&parsed); err != nil {
		return nil, err
	}
	out := make([]Place, 0, len(parsed.Places))
	for _, p := range parsed.Places {
		name := strings.TrimSpace(p.DisplayName.Text)
		if name == "" {
			continue
		}
		area, state := addressParts(p.FormattedAddress)
		kind := "Landmark"
		if len(p.Types) > 0 {
			kind = googlePlaceKind(p.Types[0])
		}
		out = append(out, Place{Name: name, Area: area, State: state, Kind: kind, Lat: p.Location.Latitude, Lng: p.Location.Longitude})
	}
	return out, nil
}

func (g *GooglePlaces) Reverse(ctx context.Context, lat, lng float64) (Place, error) {
	if g.APIKey == "" {
		return Place{}, breaker.NoKey("Google Geocoding")
	}
	u, _ := url.Parse(googleGeocodeURL)
	q := u.Query()
	q.Set("latlng", strconv.FormatFloat(lat, 'f', 6, 64)+","+strconv.FormatFloat(lng, 'f', 6, 64))
	q.Set("key", g.APIKey)
	q.Set("language", "en")
	u.RawQuery = q.Encode()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u.String(), nil)
	if err != nil {
		return Place{}, err
	}
	resp, err := g.Client.Do(req)
	if err != nil {
		// The error text holds the request URL, and the URL holds the key.
		return Place{}, breaker.StripURL(err)
	}
	defer resp.Body.Close()
	if err := breaker.FromHTTP("Google Geocoding", resp); err != nil {
		return Place{}, err
	}
	var parsed struct {
		Status       string `json:"status"`
		ErrorMessage string `json:"error_message"`
		Results      []struct {
			FormattedAddress  string `json:"formatted_address"`
			AddressComponents []struct {
				LongName string   `json:"long_name"`
				Types    []string `json:"types"`
			} `json:"address_components"`
		} `json:"results"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&parsed); err != nil {
		return Place{}, err
	}
	// The old Geocoding API answers 200 even for a denied key or a billing
	// problem and says so in the body. That is an error, not an empty place.
	if err := breaker.FromStatus("Google Geocoding", http.StatusOK, parsed.Status, parsed.ErrorMessage, 0); err != nil {
		return Place{}, err
	}
	if parsed.Status != "OK" || len(parsed.Results) == 0 {
		return Place{}, nil // nothing at that spot (ZERO_RESULTS)
	}
	area, state := "", ""
	for _, c := range parsed.Results[0].AddressComponents {
		for _, t := range c.Types {
			switch t {
			case "locality":
				if area == "" {
					area = c.LongName
				}
			case "administrative_area_level_1":
				state = c.LongName
			}
		}
	}
	name := area
	if name == "" {
		name = parsed.Results[0].FormattedAddress
	}
	return Place{Name: name, Area: area, State: state, Kind: "Area", Lat: lat, Lng: lng}, nil
}

func addressParts(address string) (area, state string) {
	parts := strings.Split(address, ",")
	for i := len(parts) - 1; i >= 0; i-- {
		p := strings.TrimSpace(parts[i])
		if strings.EqualFold(p, "Nigeria") {
			continue
		}
		if state == "" {
			state = strings.TrimSpace(strings.TrimSuffix(p, " State"))
		}
		if area == "" && i < len(parts)-1 {
			area = p
		}
	}
	return
}

func googlePlaceKind(t string) string {
	switch t {
	case "university", "school", "secondary_school", "primary_school":
		return "School"
	case "bus_station", "transit_station":
		return "Bus station"
	case "airport":
		return "Airport"
	case "hospital", "doctor":
		return "Hospital"
	case "mosque", "church":
		return "Place of worship"
	case "market", "shopping_mall", "supermarket":
		return "Market"
	case "gas_station":
		return "Fuel station"
	case "police":
		return "Police station"
	case "restaurant":
		return "Restaurant"
	case "lodging":
		return "Hotel"
	default:
		return "Landmark"
	}
}
