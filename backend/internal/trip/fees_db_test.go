package trip

import (
	"net/http"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

func TestADriverSeesTheFeeBeforeSettingAPrice(t *testing.T) {
	j := newJourney(t, "Ada Driver")
	driver := dbtest.User(t, j.pool, "Ada Driver")
	rider := dbtest.User(t, j.pool, "Ben Rider")
	fee := func() int64 {
		t.Helper()
		return jsonOf[Fees](t, j.call(driver, "driver", "GET", "/v1/driver/fees", "", http.StatusOK, "a driver asks")).CommissionPct
	}

	if got := fee(); got != 15 {
		t.Fatalf("before any rules are saved the fee is %d%%, want the .env 15%%", got)
	}
	saveRules(t, j.pool, 12, 50)
	if got := fee(); got != 12 {
		t.Fatalf("after new rules the fee is %d%%, want 12%%", got)
	}

	j.call(rider, "rider", "GET", "/v1/driver/fees", "", http.StatusForbidden, "a rider asks")
	j.call("", "", "GET", "/v1/driver/fees", "", http.StatusUnauthorized, "nobody signed in asks")
}
