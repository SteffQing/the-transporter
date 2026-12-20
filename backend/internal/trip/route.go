package trip

import (
	"encoding/json"
	"errors"
	"fmt"
	"math"
	"strconv"
	"strings"
)

// A trip's route is the road the driver will actually drive. Boarding and
// alighting points are positions on it, measured in metres from the start
// (0 = origin). Riders can get on and off anywhere along it; they don't have
// to use the stops the driver has planned (which only set the timetable).

// LatLng is a WGS84 coordinate.
type LatLng struct {
	Lat float64 `json:"lat"`
	Lng float64 `json:"lng"`
}

// routeLeg is one stretch of a trip's route as the router returned it.
type routeLeg struct {
	pts       []LatLng
	distanceM int
}

// tripRoute is the road polyline between a trip's origin and destination plus
// the distance along the road to each point.
type tripRoute struct {
	pts   []LatLng
	cum   []float64 // metres along the route at each point; cum[0] = 0
	total float64   // metres; cum[last]
}

var errNoRoute = errors.New("no driving route")

// newTripRoute stitches legs into one route. Each leg's points are scaled to
// the distance the router reported for that leg, so the cumulative distances
// add up to the real road distance even when the geometry was simplified.
func newTripRoute(legs []routeLeg) (*tripRoute, error) {
	r := &tripRoute{}
	for _, leg := range legs {
		if leg.distanceM <= 0 || len(leg.pts) < 2 {
			return nil, errNoRoute
		}
		raw := 0.0
		along := make([]float64, len(leg.pts))
		for i := 1; i < len(leg.pts); i++ {
			raw += haversineM(leg.pts[i-1].Lat, leg.pts[i-1].Lng, leg.pts[i].Lat, leg.pts[i].Lng)
			along[i] = raw
		}
		if raw <= 0 {
			return nil, errNoRoute
		}
		scale := float64(leg.distanceM) / raw
		first := 0
		if len(r.pts) > 0 && haversineM(r.pts[len(r.pts)-1].Lat, r.pts[len(r.pts)-1].Lng, leg.pts[0].Lat, leg.pts[0].Lng) < 1 {
			first = 1 // the joint belongs to the previous leg
		}
		for i := first; i < len(leg.pts); i++ {
			r.pts = append(r.pts, leg.pts[i])
			r.cum = append(r.cum, r.total+along[i]*scale)
		}
		r.total += float64(leg.distanceM)
	}
	if len(r.pts) < 2 || r.total <= 0 {
		return nil, errNoRoute
	}
	r.total = r.cum[len(r.cum)-1]
	return r, nil
}

// project finds the point on the route closest to (lat, lng): how far along
// the route that point is, and how far the given point lies off the road.
func (r *tripRoute) project(lat, lng float64) (alongM, offM float64) {
	bestOff := math.MaxFloat64
	bestAlong := 0.0
	for i := 0; i+1 < len(r.pts); i++ {
		a, b := r.pts[i], r.pts[i+1]
		t := nearestOnSegment(lat, lng, a, b)
		pLat := a.Lat + t*(b.Lat-a.Lat)
		pLng := a.Lng + t*(b.Lng-a.Lng)
		if off := haversineM(lat, lng, pLat, pLng); off < bestOff {
			bestOff = off
			bestAlong = r.cum[i] + t*(r.cum[i+1]-r.cum[i])
		}
	}
	return bestAlong, bestOff
}

// nearestOnSegment returns where the point (lat, lng) projects onto segment
// a→b, as 0 (at a) to 1 (at b). The maths is done on a local flat grid around
// the segment, accurate for the short road segments in a route.
func nearestOnSegment(lat, lng float64, a, b LatLng) float64 {
	const mPerDegLat, mPerDegLng = 110574.0, 111320.0
	midLat := (a.Lat + b.Lat) / 2
	kx := mPerDegLng * math.Cos(midLat*math.Pi/180)
	ky := mPerDegLat
	ax, ay := (a.Lng-lng)*kx, (a.Lat-lat)*ky
	bx, by := (b.Lng-lng)*kx, (b.Lat-lat)*ky
	dx, dy := bx-ax, by-ay
	den := dx*dx + dy*dy
	if den == 0 {
		return 0
	}
	t := -(ax*dx + ay*dy) / den
	if t < 0 {
		return 0
	}
	if t > 1 {
		return 1
	}
	return t
}

// pointAt is the coordinate at distance d along the route (clamped to its ends).
func (r *tripRoute) pointAt(d float64) LatLng {
	if len(r.pts) == 0 {
		return LatLng{}
	}
	if d <= 0 {
		return r.pts[0]
	}
	if d >= r.total {
		return r.pts[len(r.pts)-1]
	}
	for i := 0; i+1 < len(r.pts); i++ {
		if d <= r.cum[i+1] {
			span := r.cum[i+1] - r.cum[i]
			if span <= 0 {
				return r.pts[i]
			}
			f := (d - r.cum[i]) / span
			return LatLng{
				Lat: r.pts[i].Lat + f*(r.pts[i+1].Lat-r.pts[i].Lat),
				Lng: r.pts[i].Lng + f*(r.pts[i+1].Lng-r.pts[i].Lng),
			}
		}
	}
	return r.pts[len(r.pts)-1]
}

// geoJSON renders the route as a GeoJSON LineString for PostGIS. Coordinates
// are rounded to ~10 cm, plenty for a road.
func (r *tripRoute) geoJSON() (string, error) {
	var b strings.Builder
	b.WriteString(`{"type":"LineString","coordinates":[`)
	for i, p := range r.pts {
		if i > 0 {
			b.WriteByte(',')
		}
		b.WriteByte('[')
		b.WriteString(strconv.FormatFloat(p.Lng, 'f', 6, 64))
		b.WriteByte(',')
		b.WriteString(strconv.FormatFloat(p.Lat, 'f', 6, 64))
		b.WriteByte(']')
	}
	b.WriteString(`]}`)
	return b.String(), nil
}

// parseRouteGeoJSON rebuilds a stored route. totalM is the trip's stored road
// distance; the polyline's points are scaled to it.
func parseRouteGeoJSON(geo string, totalM int) (*tripRoute, error) {
	var shape struct {
		Coordinates [][]float64 `json:"coordinates"`
	}
	if err := json.Unmarshal([]byte(geo), &shape); err != nil {
		return nil, fmt.Errorf("route geometry: %w", err)
	}
	if totalM <= 0 || len(shape.Coordinates) < 2 {
		return nil, errNoRoute
	}
	pts := make([]LatLng, 0, len(shape.Coordinates))
	for _, c := range shape.Coordinates {
		if len(c) < 2 {
			return nil, errNoRoute
		}
		pts = append(pts, LatLng{Lat: c[1], Lng: c[0]})
	}
	raw := 0.0
	cum := make([]float64, len(pts))
	for i := 1; i < len(pts); i++ {
		raw += haversineM(pts[i-1].Lat, pts[i-1].Lng, pts[i].Lat, pts[i].Lng)
		cum[i] = raw
	}
	if raw <= 0 {
		return nil, errNoRoute
	}
	scale := float64(totalM) / raw
	for i := range cum {
		cum[i] *= scale
	}
	return &tripRoute{pts: pts, cum: cum, total: cum[len(cum)-1]}, nil
}

// stopDistances places every stop on the route (metres from the start). The
// route starts at the first stop and ends at the last.
func stopDistances(route *tripRoute, stops []Stop) []int {
	out := make([]int, len(stops))
	prev := 0
	for i, st := range stops {
		along, _ := route.project(st.Lat, st.Lng)
		d := int(math.Round(along))
		switch {
		case i == 0:
			d = 0
		case i == len(stops)-1:
			d = int(math.Round(route.total))
		}
		if d < prev {
			d = prev
		}
		if d > int(math.Round(route.total)) {
			d = int(math.Round(route.total))
		}
		out[i] = d
		prev = d
	}
	return out
}

// interpolateMinutes is the planned minutes-after-start at distance d along
// the route: straight-line interpolation between the surrounding stops.
func interpolateMinutes(stops []Stop, d float64) int {
	if len(stops) == 0 {
		return 0
	}
	if d <= float64(stops[0].DistanceFromStart) {
		return stops[0].MinutesAfterStart
	}
	last := stops[len(stops)-1]
	if d >= float64(last.DistanceFromStart) {
		return last.MinutesAfterStart
	}
	for i := 0; i+1 < len(stops); i++ {
		a, b := stops[i], stops[i+1]
		if d < float64(a.DistanceFromStart) || d > float64(b.DistanceFromStart) {
			continue
		}
		span := float64(b.DistanceFromStart - a.DistanceFromStart)
		if span <= 0 {
			return a.MinutesAfterStart
		}
		frac := (d - float64(a.DistanceFromStart)) / span
		return int(math.Round(float64(a.MinutesAfterStart) + frac*float64(b.MinutesAfterStart-a.MinutesAfterStart)))
	}
	return last.MinutesAfterStart
}

// anchorSeq is the seq of the last stop at or before distance d along the route.
func anchorSeq(stops []Stop, d float64) int {
	seq := 0
	for _, st := range stops {
		if float64(st.DistanceFromStart) <= d {
			seq = st.Seq
		}
	}
	return seq
}
