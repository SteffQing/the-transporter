package money

import "testing"

func TestNamesMatch(t *testing.T) {
	cases := []struct {
		person, holder string
		want           bool
	}{
		{"Olatunde Stephen Olagbadun", "OLAGBADUN OLATUNDE STEPHEN", true},
		{"Olatunde Stephen Olagbadun", "OLAGBADUN, STEPHEN", true},
		{"Olatunde Olagbadun", "OLAGBADUN OLATUNDE S.", true},
		{"Olatunde Olagbadun", "ADEBAYO OLATUNDE", false},
		{"Olatunde Olagbadun", "OPAY/OLATUNDE OLAGBADUN", true},
		{"Madonna", "MADONNA CICCONE", true},
		{"", "ANYONE", false},
	}
	for _, c := range cases {
		if got := NamesMatch(c.person, c.holder); got != c.want {
			t.Errorf("NamesMatch(%q, %q) = %v, want %v", c.person, c.holder, got, c.want)
		}
	}
}
