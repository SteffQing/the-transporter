package routing

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"strings"
	"sync"
)

// maxGeometryPoints caps a route line; simplifyToleranceM is how far the
// simplified line may stray from the road (it keeps the bends, drops points
// on straight stretches).
const (
	maxGeometryPoints  = 2000
	simplifyToleranceM = 8.0
)

// ORS calls the OpenRouteService directions API (driving-car).
type ORS struct {
	BaseURL string
	APIKey  string
	Client  *http.Client
}

type orsResponse struct {
	Routes []struct {
		Summary struct {
			Distance float64 `json:"distance"`
			Duration float64 `json:"duration"`
		} `json:"summary"`
		Geometry string       `json:"geometry"` // encoded polyline, precision 5
		Segments []orsSegment `json:"segments"`
	} `json:"routes"`
	Error *struct {
		Message string `json:"message"`
	} `json:"error"`
}

// ORS's public servers only plan alternatives when the approximated route is
// at most 100 km; longer trips get one route. The straight line is shorter
// than the road, so a margin keeps us under their estimate.
const orsAlternativesMaxM = 85_000

// Routes asks ORS for up to two distinct driving alternatives, or for the one
// route when the trip is too long for ORS's alternatives.
func (o *ORS) Routes(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	routes, err := o.plan(ctx, fromLat, fromLng, toLat, toLng)
	nameRoutes(routes)
	return routes, err
}

func (o *ORS) plan(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	if haversineM(fromLat, fromLng, toLat, toLng) > orsAlternativesMaxM {
		return o.longAlternatives(ctx, fromLat, fromLng, toLat, toLng)
	}
	routes, err := o.alternatives(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil && strings.Contains(err.Error(), "alternative Routes") {
		// Their estimate of the road was over the limit after all.
		return o.longAlternatives(ctx, fromLat, fromLng, toLat, toLng)
	}
	return routes, err
}

func (o *ORS) alternatives(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	base := o.BaseURL
	if base == "" {
		base = ORSBaseURL
	}
	body, err := json.Marshal(map[string]any{
		"coordinates":        [][]float64{{fromLng, fromLat}, {toLng, toLat}},
		"instructions":       true, // only for the road names (Via)
		"alternative_routes": map[string]any{"target_count": 2, "share_factor": 0.6, "weight_factor": 1.4},
	})
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		strings.TrimRight(base, "/")+"/v2/directions/driving-car", bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", o.APIKey)
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Accept", "application/json")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		return nil, fmt.Errorf("ors: %w", err)
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	var parsed orsResponse
	_ = json.Unmarshal(raw, &parsed)
	if resp.StatusCode != http.StatusOK {
		msg := strings.TrimSpace(string(raw))
		if parsed.Error != nil && parsed.Error.Message != "" {
			msg = parsed.Error.Message
		}
		if len(msg) > 200 {
			msg = msg[:200]
		}
		return nil, fmt.Errorf("ors: status %d: %s", resp.StatusCode, msg)
	}
	if len(parsed.Routes) == 0 {
		return nil, fmt.Errorf("ors: no route returned")
	}
	out := make([]Route, 0, len(parsed.Routes))
	for _, r := range parsed.Routes {
		pts, err := decodePolyline(r.Geometry, 5)
		if err != nil {
			return nil, fmt.Errorf("ors: %w", err)
		}
		out = append(out, Route{
			DistanceM: int(r.Summary.Distance + 0.5),
			DurationS: int(r.Summary.Duration + 0.5),
			roads:     mainRoads(allSteps(r.Segments), r.Summary.Distance),
			Geometry:  downsample(pts, maxGeometryPoints),
		})
	}
	return out, nil
}

// decodePolyline decodes a Google-style encoded polyline (precision 5 for ORS).
func decodePolyline(s string, precision int) ([]Point, error) {
	factor := math.Pow(10, float64(precision))
	pts := make([]Point, 0, len(s)/4)
	var lat, lng int64
	i := 0
	next := func() (int64, bool) {
		var result int64
		var shift uint
		for {
			if i >= len(s) {
				return 0, false
			}
			b := int64(s[i]) - 63
			i++
			result |= (b & 0x1f) << shift
			shift += 5
			if b < 0x20 {
				break
			}
		}
		if result&1 != 0 {
			return ^(result >> 1), true
		}
		return result >> 1, true
	}
	for i < len(s) {
		dLat, ok := next()
		if !ok {
			return nil, fmt.Errorf("bad polyline")
		}
		dLng, ok := next()
		if !ok {
			return nil, fmt.Errorf("bad polyline")
		}
		lat += dLat
		lng += dLng
		pts = append(pts, Point{Lat: float64(lat) / factor, Lng: float64(lng) / factor})
	}
	return pts, nil
}

// downsample keeps at most max points, preserving order and the last point.
func (o *ORS) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error) {
	r, err := o.through(ctx, []Point{{fromLat, fromLng}, {toLat, toLng}})
	one := []Route{r}
	nameRoutes(one)
	r = one[0]
	return r, err
}

// through plans one driving route along the given points, in order. Middle
// points snap to the nearest road however far it is, so a nudge off the
// direct line never fails for being in a field.
func (o *ORS) through(ctx context.Context, points []Point) (Route, error) {
	base := o.BaseURL
	if base == "" {
		base = ORSBaseURL
	}
	coords := make([][]float64, len(points))
	for i, p := range points {
		coords[i] = []float64{p.Lng, p.Lat}
	}
	payload := map[string]any{"coordinates": coords, "instructions": true} // for the road names (Via)
	if len(points) > 2 {
		radiuses := make([]float64, len(points))
		for i := range radiuses {
			radiuses[i] = -1
		}
		payload["radiuses"] = radiuses
	}
	body, err := json.Marshal(payload)
	if err != nil {
		return Route{}, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		strings.TrimRight(base, "/")+"/v2/directions/driving-car", bytes.NewReader(body))
	if err != nil {
		return Route{}, err
	}
	req.Header.Set("Authorization", o.APIKey)
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Accept", "application/json")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		return Route{}, fmt.Errorf("ors: %w", err)
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	var parsed orsResponse
	_ = json.Unmarshal(raw, &parsed)
	if resp.StatusCode != http.StatusOK {
		msg := strings.TrimSpace(string(raw))
		if parsed.Error != nil && parsed.Error.Message != "" {
			msg = parsed.Error.Message
		}
		if len(msg) > 200 {
			msg = msg[:200]
		}
		return Route{}, fmt.Errorf("ors: status %d: %s", resp.StatusCode, msg)
	}
	if len(parsed.Routes) == 0 {
		return Route{}, fmt.Errorf("ors: no route returned")
	}
	r := parsed.Routes[0]
	pts, err := decodePolyline(r.Geometry, 5)
	if err != nil {
		return Route{}, fmt.Errorf("ors: %w", err)
	}
	return Route{
		DistanceM: int(r.Summary.Distance + 0.5),
		DurationS: int(r.Summary.Duration + 0.5),
		roads:     mainRoads(allSteps(r.Segments), r.Summary.Distance),
		Geometry:  downsample(pts, maxGeometryPoints),
	}, nil
}

// Long trips: ORS won't plan alternatives over 100 km, so we make them. The
// direct route comes first; then routes forced through a point beside the
// middle of the trip, on both sides and at two distances (a quarter and
// nearly half the straight-line length). Lokoja's side of Adavi–Minna goes
// by Lapai; a nudge east finds the Abuja side by Zuba. A candidate is kept
// only when it is a real road choice: not much slower than the direct one
// and mostly on different roads from the routes already kept.
var viaOffsets = []float64{0.25, -0.25, 0.45, -0.45}

const (
	maxRouteChoices = 3
	maxDetourFactor = 1.6  // slower than this times the direct drive is not a choice
	maxSharedFrac   = 0.7  // sharing more than this with a kept route is the same route
	sharedWithinM   = 2000 // points this close to a kept route count as shared road
)

func (o *ORS) longAlternatives(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	direct, err := o.Route(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, err
	}
	type result struct {
		route Route
		err   error
	}
	results := make([]result, len(viaOffsets))
	var wg sync.WaitGroup
	for i, frac := range viaOffsets {
		wg.Add(1)
		go func(i int, frac float64) {
			defer wg.Done()
			via := sidePoint(fromLat, fromLng, toLat, toLng, frac)
			r, err := o.through(ctx, []Point{{fromLat, fromLng}, via, {toLat, toLng}})
			results[i] = result{r, err}
		}(i, frac)
	}
	wg.Wait()
	// Kept in viaOffsets order, so planning again (publishing) gives the same list.
	return pickChoices(direct, func(yield func(Route) bool) {
		for _, r := range results {
			if r.err == nil && !yield(r.route) {
				return
			}
		}
	}), nil
}

// pickChoices keeps the direct route and up to two candidates that are real
// alternatives to it and to each other.
func pickChoices(direct Route, candidates func(func(Route) bool)) []Route {
	out := []Route{direct}
	candidates(func(c Route) bool {
		if direct.DurationS > 0 && float64(c.DurationS) > maxDetourFactor*float64(direct.DurationS) {
			return true
		}
		for _, kept := range out {
			if sharedFraction(c.Geometry, kept.Geometry) > maxSharedFrac {
				return true
			}
		}
		out = append(out, c)
		return len(out) < maxRouteChoices
	})
	return out
}

// sidePoint is the trip's midpoint moved sideways (left of travel for a
// positive frac) by frac times the straight-line length.
func sidePoint(fromLat, fromLng, toLat, toLng, frac float64) Point {
	midLat, midLng := (fromLat+toLat)/2, (fromLng+toLng)/2
	k := math.Cos(midLat * math.Pi / 180)
	dy, dx := toLat-fromLat, (toLng-fromLng)*k // in "latitude degrees"
	n := math.Hypot(dx, dy)
	if n == 0 {
		return Point{midLat, midLng}
	}
	// Left of travel is (-dy, dx); scaled to frac of the length.
	return Point{Lat: midLat + dx/n*frac*n, Lng: midLng + (-dy/n*frac*n)/k}
}

// sharedFraction is the share of a's points that lie within sharedWithinM of
// b's line.
func sharedFraction(a, b []Point) float64 {
	if len(a) == 0 || len(b) == 0 {
		return 0
	}
	shared := 0
	for _, p := range a {
		if distanceToLineM(p, b) <= sharedWithinM {
			shared++
		}
	}
	return float64(shared) / float64(len(a))
}

// distanceToLineM is how far p is from the polyline, on a flat projection
// around p (fine at the few kilometres this is used for).
func distanceToLineM(p Point, line []Point) float64 {
	const mPerDeg = 111_320.0
	k := math.Cos(p.Lat * math.Pi / 180)
	xy := func(q Point) (float64, float64) { return (q.Lng - p.Lng) * k * mPerDeg, (q.Lat - p.Lat) * mPerDeg }
	best := math.Inf(1)
	if len(line) == 1 {
		x, y := xy(line[0])
		return math.Hypot(x, y)
	}
	for i := 0; i+1 < len(line); i++ {
		ax, ay := xy(line[i])
		bx, by := xy(line[i+1])
		dx, dy := bx-ax, by-ay
		t := 0.0
		if l2 := dx*dx + dy*dy; l2 > 0 {
			t = math.Max(0, math.Min(1, -(ax*dx+ay*dy)/l2))
		}
		if d := math.Hypot(ax+t*dx, ay+t*dy); d < best {
			best = d
		}
	}
	return best
}

// downsample keeps a route's shape: Douglas–Peucker within
// simplifyToleranceM, then, only if that is still over max points, even
// thinning. (It used to thin evenly to 300 points, which cut every bend on a
// long trip.)
func downsample(pts []Point, max int) []Point {
	out := simplify(pts, simplifyToleranceM)
	if max <= 1 || len(out) <= max {
		return out
	}
	step := float64(len(out)-1) / float64(max-1)
	thin := make([]Point, 0, max)
	for i := 0; i < max-1; i++ {
		thin = append(thin, out[int(float64(i)*step+0.5)])
	}
	return append(thin, out[len(out)-1])
}

// simplify drops points that lie within tolM of the line between the points
// kept either side of them (Douglas–Peucker, without recursion).
func simplify(pts []Point, tolM float64) []Point {
	if len(pts) < 3 {
		return pts
	}
	keep := make([]bool, len(pts))
	keep[0], keep[len(pts)-1] = true, true
	stack := [][2]int{{0, len(pts) - 1}}
	for len(stack) > 0 {
		span := stack[len(stack)-1]
		stack = stack[:len(stack)-1]
		a, b := span[0], span[1]
		if b-a < 2 {
			continue
		}
		far, farD := -1, tolM
		seg := []Point{pts[a], pts[b]}
		for i := a + 1; i < b; i++ {
			if d := distanceToLineM(pts[i], seg); d > farD {
				far, farD = i, d
			}
		}
		if far >= 0 {
			keep[far] = true
			stack = append(stack, [2]int{a, far}, [2]int{far, b})
		}
	}
	out := make([]Point, 0, len(pts)/4)
	for i, k := range keep {
		if k {
			out = append(out, pts[i])
		}
	}
	return out
}
