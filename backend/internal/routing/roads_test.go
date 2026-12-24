package routing

import (
	"reflect"
	"testing"
)

func TestMainRoadsListsTheRoadsThatCarryTheTrip(t *testing.T) {
	steps := []orsStep{
		{Distance: 2000, Name: "Ibrahim Babangida Way"},
		{Distance: 150000, Name: "A2"},
		{Distance: 500, Name: "-"},
		{Distance: 90000, Name: "Lokoja-Abuja Road"},
		{Distance: 40000, Name: "A2"},
		{Distance: 3000, Name: ""},
	}
	if got := mainRoads(steps, 285500); !reflect.DeepEqual(got, []string{"A2", "Lokoja-Abuja Road"}) {
		t.Fatalf("got %q", got)
	}
	if got := mainRoads([]orsStep{{Distance: 95000, Name: "A124"}, {Distance: 5000, Name: "Market Road"}}, 100000); !reflect.DeepEqual(got, []string{"A124"}) {
		t.Fatalf("got %q", got)
	}
	if got := mainRoads([]orsStep{{Distance: 1000, Name: "-"}}, 1000); len(got) != 0 {
		t.Fatalf("unnamed roads gave %q", got)
	}
}

// Roads every route uses don't tell them apart, so they're left out.
func TestNameRoutesSaysWhatSetsEachApart(t *testing.T) {
	routes := []Route{
		{roads: []string{"F119"}},
		{roads: []string{"F119", "Bida-Minna Road"}},
		{roads: []string{"F119", "A2", "A124"}},
	}
	nameRoutes(routes)
	got := []string{routes[0].Via, routes[1].Via, routes[2].Via}
	want := []string{"F119", "Bida-Minna Road", "A2 and A124"}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("got %q, want %q", got, want)
	}
	one := []Route{{roads: []string{"A2", "A124"}}}
	nameRoutes(one)
	if one[0].Via != "A2 and A124" {
		t.Fatalf("a lone route: %q", one[0].Via)
	}
}

func TestRoadNamesAreTidied(t *testing.T) {
	for raw, want := range map[string]string{
		"Federal Road F215 Owo - Tegina, F215":    "F215",
		"Federal Road F.126 Zungeru - Izom, F126": "F126",
		"Bida-Minna Road":                         "Bida-Minna Road",
		"A2":                                      "A2",
		" Lokoja Road, Kogi ":                     "Lokoja Road",
	} {
		if got := roadName(raw); got != want {
			t.Errorf("roadName(%q) = %q, want %q", raw, got, want)
		}
	}
}

func TestTrafficDelayNeverGoesNegative(t *testing.T) {
	if d := trafficDelay(100, "130s"); d == nil || *d != 0 {
		t.Fatalf("faster than empty roads: %v", d)
	}
	if d := trafficDelay(100, ""); d != nil {
		t.Fatalf("no traffic-free time should give no delay, got %d", *d)
	}
}
