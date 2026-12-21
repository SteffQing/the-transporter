// Package listing is for the admin site's long lists: pages that carry on from
// the last row seen, and what someone typed turned into LIKE patterns.
package listing

import (
	"encoding/base64"
	"net/http"
	"regexp"
	"strings"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// PageSize is how many rows a list returns at a time.
const PageSize = 50

// Query is one page of a list.
type Query struct {
	Filter string // the list's own filter: a status or a role, "" for all
	Q      string // what they searched for, "" for everything
	After  Cursor
}

// Cursor is the last row someone has: rows are ordered by time, then id. The
// zero one is the start of the list.
type Cursor struct {
	At time.Time
	ID string
}

func (c Cursor) String() string {
	return base64.RawURLEncoding.EncodeToString([]byte(c.At.UTC().Format(time.RFC3339Nano) + " " + c.ID))
}

// Time is nil at the start of the list.
func (c Cursor) Time() *time.Time {
	if c.ID == "" {
		return nil
	}
	return &c.At
}

func parseCursor(s string) (Cursor, error) {
	if s == "" {
		return Cursor{}, nil
	}
	bad := httpx.BadRequest("that page doesn't exist. Reload the list")
	raw, err := base64.RawURLEncoding.DecodeString(s)
	if err != nil {
		return Cursor{}, bad
	}
	at, id, _ := strings.Cut(string(raw), " ")
	t, err := time.Parse(time.RFC3339Nano, at)
	if err != nil || !cursorID.MatchString(id) {
		return Cursor{}, bad
	}
	return Cursor{t, id}, nil
}

// Read takes a page from ?<filter>=&after= or, for a search, from the body
// {q, <filter>, after}. A search is a POST so that names and phone numbers stay
// out of URLs and logs.
func Read(r *http.Request, filter string) (Query, error) {
	in := map[string]string{}
	if r.Method == http.MethodPost {
		if err := httpx.Decode(r, &in); err != nil {
			return Query{}, err
		}
	} else {
		in[filter], in["after"] = r.URL.Query().Get(filter), r.URL.Query().Get("after")
	}
	q := Query{Filter: in[filter], Q: strings.TrimSpace(in["q"])}
	if len([]rune(q.Q)) > 100 {
		return q, httpx.BadRequest("search for at most 100 characters")
	}
	var err error
	q.After, err = parseCursor(in["after"])
	return q, err
}

// Cut takes the PageSize+1 rows a query asked for and returns a page of them,
// with where the next one starts, or nil if this is the last.
func Cut[T any](rows []T, at func(T) Cursor) ([]T, *string) {
	if rows == nil {
		rows = []T{}
	}
	if len(rows) <= PageSize {
		return rows, nil
	}
	rows = rows[:PageSize]
	next := at(rows[PageSize-1]).String()
	return rows, &next
}

var (
	cursorID   = regexp.MustCompile(`^[0-9A-Za-z-]{1,64}$`)
	likeEscape = strings.NewReplacer(`\`, `\\`, `%`, `\%`, `_`, `\_`)
	notPlate   = regexp.MustCompile(`[^A-Za-z0-9]+`)
	phoneMarks = strings.NewReplacer(" ", "", "-", "", "(", "", ")", "", ".", "")
)

// Escape makes text safe inside a LIKE pattern.
func Escape(q string) string { return likeEscape.Replace(q) }

// Phone turns what someone typed into a LIKE pattern for numbers saved as
// +2348031234567, or "" if it isn't a phone number. 0803 and +234803 find the
// same people.
func Phone(q string) string {
	q = phoneMarks.Replace(q)
	digits := strings.TrimPrefix(q, "+")
	if digits == "" || strings.Trim(digits, "0123456789") != "" {
		return ""
	}
	switch {
	case q != digits:
		return "+" + digits + "%"
	case digits[0] == '0':
		return "+234" + digits[1:] + "%"
	}
	return "%" + digits + "%"
}

// Plate ignores spaces and dashes: kja-482 finds KJA 482 XA.
func Plate(q string) string {
	if q = notPlate.ReplaceAllString(q, ""); len(q) < 3 {
		return ""
	}
	return "%" + q + "%"
}

// Person is SQL that says whether a user u with drivers row d matches a search:
// $1 is Escape(q), $2 is Phone(q) and $3 is Plate(q). An empty search matches
// everyone.
const Person = `(u.full_name ILIKE '%' || $1::text || '%' OR u.email::text ILIKE '%' || $1::text || '%'
	OR ($2::text <> '' AND u.phone LIKE $2::text)
	OR ($3::text <> '' AND regexp_replace(d.plate_number, '[^A-Za-z0-9]', '', 'g') ILIKE $3::text))`
