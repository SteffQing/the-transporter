package trip

import (
	"context"
	"net/http"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/rules"
)

// Fees is what a driver needs to know before setting a price: the share the
// platform keeps of each seat. It is the share a booking made now would take.
type Fees struct {
	CommissionPct int64 `json:"commission_pct"`
}

// CurrentFees is the newest saved rules, or the .env ones before any are saved,
// the same choice a new booking makes.
func (s *Service) CurrentFees(ctx context.Context) (Fees, error) {
	cur, err := rules.Current(ctx, s.pool)
	if err != nil {
		return Fees{}, err
	}
	if cur == nil {
		return Fees{CommissionPct: s.cfg.Rates.CommissionPct}, nil
	}
	return Fees{CommissionPct: cur.CommissionPct}, nil
}

func (h *Handler) fees(w http.ResponseWriter, r *http.Request) error {
	f, err := h.svc.CurrentFees(r.Context())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, f)
}
