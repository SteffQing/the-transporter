package routing

import (
	"regexp"
	"sort"
	"strings"
)

// orsStep is one turn-by-turn step; only its road and length are used.
type orsStep struct {
	Distance float64 `json:"distance"`
	Name     string  `json:"name"`
}

type orsSegment struct {
	Steps []orsStep `json:"steps"`
}

func allSteps(segs []orsSegment) []orsStep {
	var out []orsStep
	for _, s := range segs {
		out = append(out, s.Steps...)
	}
	return out
}

// mainRoads lists up to three roads that carry most of a route, in the order
// they're driven. A road counts when it covers at least an eighth of the
// trip; unnamed stretches never do.
func mainRoads(steps []orsStep, totalM float64) []string {
	if totalM <= 0 {
		return nil
	}
	length := map[string]float64{}
	first := map[string]int{}
	for i, s := range steps {
		name := roadName(s.Name)
		if name == "" || name == "-" {
			continue
		}
		if _, seen := first[name]; !seen {
			first[name] = i
		}
		length[name] += s.Distance
	}
	var names []string
	for n, m := range length {
		if m >= totalM/8 {
			names = append(names, n)
		}
	}
	sort.Slice(names, func(i, j int) bool { return length[names[i]] > length[names[j]] })
	if len(names) > 3 {
		names = names[:3]
	}
	sort.Slice(names, func(i, j int) bool { return first[names[i]] < first[names[j]] })
	return names
}

// nameRoutes sets each route's Via from its main roads, leaving out roads
// every alternative uses so the names tell them apart: "A2" and
// "Bida-Minna Road" rather than "F119" three times. A route with nothing of
// its own keeps its shared roads. At most two names.
func nameRoutes(routes []Route) {
	shared := map[string]int{}
	for _, r := range routes {
		for _, n := range r.roads {
			shared[n]++
		}
	}
	for i := range routes {
		var own []string
		for _, n := range routes[i].roads {
			if len(routes) < 2 || shared[n] < len(routes) {
				own = append(own, n)
			}
		}
		if len(own) == 0 {
			own = routes[i].roads
		}
		if len(own) > 2 {
			own = own[:2]
		}
		routes[i].Via = strings.Join(own, " and ")
	}
}

var roadCode = regexp.MustCompile(`^[A-Z]{1,2}\.?\s?\d+[A-Z]?$`)

// roadName tidies an OpenStreetMap road name as ORS gives it. "Federal Road
// F215 Owo - Tegina, F215" (a name, then its code) becomes the code "F215";
// a plain name like "Bida-Minna Road" stays.
func roadName(raw string) string {
	raw = strings.TrimSpace(raw)
	parts := strings.Split(raw, ",")
	for i := len(parts) - 1; i >= 0; i-- {
		if p := strings.TrimSpace(parts[i]); roadCode.MatchString(p) {
			return strings.ReplaceAll(strings.ReplaceAll(p, ".", ""), " ", "")
		}
	}
	return strings.TrimSpace(parts[0])
}
