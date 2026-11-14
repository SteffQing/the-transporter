package dispatch

import (
	"testing"
	"time"
)

func TestNearestOrdersAndFilters(t *testing.T) {
	idx := NewIndex(time.Minute)
	idx.GoOnline("near", 7.8023, 6.7429)
	idx.GoOnline("far", 7.8370, 6.7290) // about 4km away
	idx.GoOnline("busy", 7.8024, 6.7430)
	idx.SetBusy("busy", true)
	idx.GoOnline("excluded", 7.8025, 6.7431)

	got := idx.Nearest(7.8023, 6.7429, 10_000, map[string]bool{"excluded": true})
	if len(got) != 2 || got[0].DriverID != "near" || got[1].DriverID != "far" {
		t.Fatalf("unexpected candidates: %+v", got)
	}

	got = idx.Nearest(7.8023, 6.7429, 1_000, nil)
	if len(got) != 2 { // near + excluded (no longer excluded); far is out of radius
		t.Fatalf("radius filter failed: %+v", got)
	}
}

func TestStaleDriversSkipped(t *testing.T) {
	idx := NewIndex(time.Minute)
	idx.GoOnline("d1", 7.8, 6.7)
	idx.drivers["d1"].loc.UpdatedAt = time.Now().Add(-2 * time.Minute)
	if got := idx.Nearest(7.8, 6.7, 1000, nil); len(got) != 0 {
		t.Fatalf("stale driver returned: %+v", got)
	}
}

func TestUpdateIgnoredWhenOffline(t *testing.T) {
	idx := NewIndex(time.Minute)
	if idx.Update("ghost", 7.8, 6.7) {
		t.Fatal("update for offline driver should be ignored")
	}
}
