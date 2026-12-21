package drivers

import "testing"

func TestCheckVehicleKeepsSeatsWithinTheType(t *testing.T) {
	for _, tc := range []struct {
		name, given string
		seats       int
		want        string // empty means refused
	}{
		{"derived car", "", 4, "car"},
		{"derived suv", "", 5, "suv"},
		{"derived minibus", "", 18, "minibus"},
		{"derived bus", "", 19, "bus"},
		{"given type is kept", "suv", 4, "suv"},
		{"case and spaces don't matter", " Bus ", 60, "bus"},
		{"too many for a car", "car", 5, ""},
		{"too many for any vehicle", "", 61, ""},
		{"no seats", "car", 0, ""},
		{"unknown type", "boat", 4, ""},
	} {
		t.Run(tc.name, func(t *testing.T) {
			got, err := CheckVehicle(tc.given, tc.seats)
			if got != tc.want || (err != nil) != (tc.want == "") {
				t.Fatalf("CheckVehicle(%q, %d) = %q, %v; want %q", tc.given, tc.seats, got, err, tc.want)
			}
		})
	}
}
