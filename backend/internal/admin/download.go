package admin

import (
	"encoding/csv"
	"fmt"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

var lagos = time.FixedZone("WAT", 3600) // Nigeria has no daylight saving

// safeCell stops a spreadsheet running a cell as a formula. A name is typed by
// the person it belongs to, so it could be =HYPERLINK(...).
func safeCell(s string) string {
	if t := strings.TrimLeft(s, " \u00a0"); t != "" && strings.ContainsRune("=+-@\t\r\n＝＋－＠", []rune(t)[0]) {
		return "'" + s
	}
	return s
}

// naira writes kobo as a plain number a spreadsheet can add up: 1234.50.
func naira(kobo int64) string { return fmt.Sprintf("%d.%02d", kobo/100, kobo%100) }

var (
	kindWords   = map[string]string{"payment": "Booking payment", "refund": "Refund to passenger", "payout": "Payout to driver"}
	statusWords = map[string]string{"paid": "Received", "part_paid": "Part paid", "closed": "Closed, refunded", "ready": "Not withdrawn yet",
		"requested": "Needs approval", "queued": "Sending", "pending": "Bank processing", "sent": "Sent", "failed": "Failed", "needs_account": "Waiting for bank details"}
)

func word(words map[string]string, key string) string {
	if w, ok := words[key]; ok {
		return w
	}
	return key
}

// moneyCSV streams the money list for a range of Lagos days, both included,
// oldest first. The log entry is saved before the first byte leaves.
func (h *Handler) moneyCSV(w http.ResponseWriter, r *http.Request) error {
	ctx := r.Context()
	from, err1 := time.ParseInLocation(time.DateOnly, r.URL.Query().Get("from"), lagos)
	to, err2 := time.ParseInLocation(time.DateOnly, r.URL.Query().Get("to"), lagos)
	if err1 != nil || err2 != nil {
		return httpx.BadRequest("choose a first and a last day")
	}
	if to.Before(from) {
		return httpx.BadRequest("the last day is before the first")
	}
	days := from.Format(time.DateOnly) + " to " + to.Format(time.DateOnly)
	if err := db.InTx(ctx, h.store.pool, func(tx pgx.Tx) error {
		return activity.Log(ctx, tx, activity.Entry{AdminID: httpx.Caller(ctx).UserID, Action: activity.MoneyDownloaded, Detail: days})
	}); err != nil {
		return err
	}
	rows, err := h.store.pool.Query(ctx, `SELECT `+moveCols+` FROM `+moneyMoves+` WHERE m.at >= $1 AND m.at < $2 ORDER BY m.at, m.id`, from, to.AddDate(0, 0, 1))
	if err != nil {
		return err
	}
	defer rows.Close()

	w.Header().Set("Content-Type", "text/csv; charset=utf-8")
	w.Header().Set("Content-Disposition", `attachment; filename="transporter-money-`+strings.ReplaceAll(days, " ", "-")+`.csv"`)
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	_, _ = w.Write([]byte("\ufeff")) // so Excel reads accents in names
	out := csv.NewWriter(w)
	_ = out.Write([]string{"Date (Lagos)", "Time", "In or out", "Movement", "Name", "Email", "Amount (NGN)", "Status", "Reference"})
	for rows.Next() {
		var m Movement
		if err := rows.Scan(&m.ID, &m.TransferID, &m.UserID, &m.Kind, &m.Email, &m.FullName, &m.AmountKobo, &m.Status, &m.Error, &m.At); err != nil {
			cutOff(err)
		}
		way := "Out"
		if m.Kind == "payment" {
			way = "In"
		}
		at := m.At.In(lagos)
		if err := out.Write([]string{at.Format(time.DateOnly), at.Format("15:04"), way, word(kindWords, m.Kind), safeCell(m.FullName), safeCell(m.Email),
			naira(m.AmountKobo), word(statusWords, m.Status), m.ID}); err != nil {
			cutOff(err)
		}
	}
	if err := rows.Err(); err != nil {
		cutOff(err)
	}
	out.Flush()
	return nil
}

// cutOff breaks the connection, so a download that failed halfway is an error
// in the browser and not a file that looks complete.
func cutOff(err error) {
	slog.Error("money download stopped", "err", err)
	panic(http.ErrAbortHandler)
}
