// One person: who they are, what was checked, what they drove, booked, paid and
// were paid, what admins did about them, and what an admin can do now.
import { useEffect, useState } from "react";
import { api, photoUrl, type PersonBooking, type PersonDetail, type PersonTrip } from "../api";
import { BlockForm, SuspendForm } from "../components/restrict";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, Sheet, Status, type Tone } from "../components/ui";
import { money, plural, when } from "../format";
import { useApi } from "../hooks";
import { checkText } from "./Checks";
import { movementColumns } from "./Overview";
import { driverText, driverTone } from "./People";
import { activityColumns } from "./Activity";
import { bookingText, CancelBookingForm, CancelTripForm, departs, tripText } from "./Trips";

const checkStatus: Record<PersonDetail["checks"][number]["status"], [string, Tone]> = {
  submitted: ["Waiting for review", "wait"],
  approved: ["Approved", "good"],
  rejected: ["Rejected", "bad"],
  withdrawn: ["Vehicle deleted", "plain"],
};

/** A route, with why it was called off under it. */
const withReason = (route: string, reason: string | null) => (
  <>
    {route}
    {reason && <span className="cell-note">{reason}</span>}
  </>
);

const tripColumns: Column<PersonTrip>[] = [
  { key: "route", header: "Route", value: (t) => t.route, cell: (t) => withReason(t.route || "No stops", t.cancel_reason), phone: "title" },
  { key: "departs", header: "Departs", value: (t) => t.departure_at, cell: (t) => departs(t.departure_at), sortable: true },
  { key: "seats", header: "Seats", value: (t) => t.seats_confirmed, cell: (t) => `${t.seats_confirmed} of ${t.seats_total}`, align: "end", phone: "hide" },
  { key: "status", header: "Status", value: (t) => tripText[t.status][0], cell: (t) => <Status tone={tripText[t.status][1]}>{tripText[t.status][0]}</Status> },
  { key: "paid", header: "Paid", value: (t) => t.paid_kobo, cell: (t) => money(t.paid_kobo), align: "end", phone: "aside" },
];

const bookingColumns: Column<PersonBooking>[] = [
  { key: "route", header: "From and to", value: (b) => b.route, cell: (b) => withReason(b.route, b.cancel_reason), phone: "title" },
  { key: "when", header: "Pickup", value: (b) => b.board_at, cell: (b) => departs(b.board_at), sortable: true },
  { key: "driver", header: "Driver", value: (b) => b.driver_name, cell: (b) => <PersonLink id={b.driver_id} name={b.driver_name} /> },
  { key: "status", header: "Status", value: (b) => bookingText[b.status][0], cell: (b) => <Status tone={bookingText[b.status][1]}>{bookingText[b.status][0]}</Status> },
  { key: "fare", header: "Fare", value: (b) => b.amount_kobo, cell: (b) => money(b.amount_kobo), align: "end", phone: "aside" },
];

// The person is only worth naming when it was about someone else, such as the driver of their trip.
const actionColumns = (id: string) => activityColumns((a) => a.person_id !== id);

const moneyColumns = movementColumns.filter((c) => c.key !== "who");

export function Person({ id }: { id: string }) {
  const { data: p, error, reload } = useApi<PersonDetail>(`/v1/admin/people/${encodeURIComponent(id)}`);
  const [sheet, setSheet] = useState<"block" | "suspend" | { trip: PersonTrip } | { booking: PersonBooking } | null>(null);
  const [done, setDone] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  if (!p) {
    return error ? <ErrorNote message={error} onRetry={reload} /> : <div className="skeleton block" style={{ height: 240 }} aria-busy="true" />;
  }
  if (p.deleted_at) {
    return (
      <>
        <PageHead title="Deleted account" />
        <p className="muted">This person closed their account on {when(p.deleted_at)}. Their details are gone. Past trips and payments stay in our records without a name.</p>
      </>
    );
  }

  const name = p.full_name || p.email;
  const isStaff = p.role === "admin" || p.role === "super_admin";
  const finish = (msg: string) => {
    setSheet(null);
    setDone(msg);
    reload();
  };
  async function undo(path: string, msg: string) {
    setBusy(true);
    setDone(null);
    setActionError(null);
    try {
      await api(path, { method: "POST" });
      finish(msg);
    } catch (e) {
      setActionError(e instanceof Error ? e.message : "That didn't work.");
    } finally {
      setBusy(false);
    }
  }
  const open = (s: typeof sheet) => (setDone(null), setActionError(null), setSheet(s));

  return (
    <>
      <div className="person-head">
        <Photo name={name} photo={p.photo} />
        <div>
          <h1>{name}</h1>
          <div className="person-tags">
            <span>{p.role === "super_admin" ? "Super admin" : p.role === "admin" ? "Admin" : p.driver ? "Driver" : "Passenger"}</span>
            {p.blocked && <Status tone="bad">Blocked</Status>}
            {p.driver && <Status tone={driverTone[p.driver.status]}>{p.driver.status === "pending" ? "Not approved yet" : driverText[p.driver.status]}</Status>}
            <Status tone={p.id_verified_at ? "good" : "wait"}>{p.id_verified_at ? "Identity checked" : "Identity not checked"}</Status>
          </div>
        </div>
      </div>

      {done && <p className="toast" role="status">{done}</p>}
      <ErrorNote message={actionError ?? error} />

      <div className="row person-actions">
        {p.driver?.status === "suspended" && (
          <button disabled={busy} onClick={() => undo(`/v1/admin/drivers/${p.id}/approve`, "Suspension lifted. They can publish trips and take new passengers again.")}>Lift suspension</button>
        )}
        {p.driver && p.driver.status !== "suspended" && <button className="ghost danger" onClick={() => open("suspend")}>Suspend driver</button>}
        {p.blocked && <button disabled={busy} onClick={() => undo(`/v1/admin/people/${p.id}/unblock`, "Unblocked. They can use the app again.")}>Unblock</button>}
        {!p.blocked && !isStaff && <button className="ghost danger" onClick={() => open("block")}>Block this person</button>}
      </div>

      {p.restrictions.length > 0 && (
        <ul className="notes">
          {p.restrictions.map((r) => (
            <li key={r.kind + r.created_at} data-active={!r.lifted_at || undefined}>
              <strong>{r.kind === "block" ? "Blocked" : "Suspended"}: {r.reason}</strong>
              <span>
                {when(r.created_at)}
                {r.by && ` by ${r.by}`}
                {r.lifted_at && `. Lifted ${when(r.lifted_at)}${r.lifted_by ? ` by ${r.lifted_by}` : ""}`}
              </span>
            </li>
          ))}
        </ul>
      )}

      <div className="person-facts">
        <section className="section">
          <h2>Details</h2>
          <dl className="pairs">
            <dt>Phone</dt>
            <dd>{p.phone ? <a href={`tel:${p.phone}`}>{p.phone}</a> : "Not added"}</dd>
            <dt>Email</dt>
            <dd><a href={`mailto:${p.email}`}>{p.email}</a></dd>
            <dt>Joined</dt>
            <dd>{when(p.created_at)}</dd>
            {p.driver && (
              <>
                <dt>Vehicle</dt>
                <dd>{`${p.driver.vehicle_color} ${p.driver.vehicle_make} ${p.driver.vehicle_model}`.trim()}, {plural(p.driver.seats, "seat")}</dd>
                <dt>Plate</dt>
                <dd>{p.driver.plate_number}</dd>
              </>
            )}
          </dl>
        </section>
        <section className="section">
          <h2>Bank account</h2>
          {p.bank ? (
            <dl className="pairs">
              <dt>Bank</dt>
              <dd>{p.bank.bank_name}</dd>
              <dt>Number</dt>
              <dd className="fig">{p.bank.account_number ?? `Ends in ${p.bank.last4}`}</dd>
              <dt>Name</dt>
              <dd>{p.bank.account_name}</dd>
            </dl>
          ) : (
            <p className="muted">They haven't added one.</p>
          )}
        </section>
        <section className="section">
          <h2>Checks</h2>
          {p.checks.length ? (
            <ul className="lines">
              {p.checks.map((c) => (
                <li key={c.id}>
                  <span>
                    {checkText[c.kind]}
                    <span className="muted small">{[when(c.reviewed_at ?? c.submitted_at), c.reviewed_by && `by ${c.reviewed_by}`].filter(Boolean).join(", ")}</span>
                    {c.note && <span className="small">{c.note}</span>}
                  </span>
                  <Status tone={checkStatus[c.status][1]}>{checkStatus[c.status][0]}</Status>
                </li>
              ))}
            </ul>
          ) : (
            <p className="muted">They haven't sent anything to check.</p>
          )}
        </section>
        <section className="section">
          <h2>Ratings</h2>
          {p.rating === null ? (
            <p className="muted">Nobody has rated them yet.</p>
          ) : (
            <>
              <p><span className="fig">{p.rating.toFixed(1)}</span> out of 5, from {plural(p.rating_count, "rating")}</p>
              <ul className="lines">
                {p.ratings.slice(0, 5).map((r) => <RatingLine key={r.id} r={r} />)}
              </ul>
              {p.ratings.length > 5 && (
                <details>
                  <summary>Show {p.ratings.length - 5} more</summary>
                  <ul className="lines">
                    {p.ratings.slice(5).map((r) => <RatingLine key={r.id} r={r} />)}
                  </ul>
                </details>
              )}
            </>
          )}
        </section>
      </div>

      {(p.driver || p.trips.length > 0) && (
        <section className="section">
          <h2>Trips they drove</h2>
          <Table
            label="Trips they drove"
            rows={p.trips}
            columns={tripColumns}
            rowKey={(t) => t.id}
            pageSize={10}
            actions={(t) =>
              t.status === "published" || t.status === "in_progress" ? (
                <button className="ghost danger" onClick={() => open({ trip: t })}>Cancel trip</button>
              ) : null
            }
            empty="They haven't published a trip yet."
          />
        </section>
      )}

      <section className="section">
        <h2>Bookings they made</h2>
        <Table
          label="Bookings they made"
          rows={p.bookings}
          columns={bookingColumns}
          rowKey={(b) => b.id}
          pageSize={10}
          actions={(b) =>
            typeof b.admin_refund_kobo === "number" ? (
              <button className="ghost danger" onClick={() => open({ booking: b })}>Cancel booking</button>
            ) : null
          }
          empty="They haven't booked a seat yet."
        />
      </section>

      <section className="section">
        <h2>Money in and out</h2>
        <p className="muted">
          Paid us {money(p.paid_in_kobo)}. We sent them {money(p.sent_kobo)} and still owe them {money(p.owed_kobo)}.
        </p>
        <Table label="Money in and out" rows={p.money} columns={moneyColumns} rowKey={(m) => m.id} pageSize={10} empty="No money has moved yet." />
      </section>

      {p.activity && (
        <section className="section">
          <h2>What admins did</h2>
          <Table label="What admins did" rows={p.activity} columns={actionColumns(p.id)} rowKey={(a) => String(a.id)} pageSize={10} empty="Nothing yet." />
        </section>
      )}

      <Sheet
        open={sheet !== null}
        title={sheet === "block" ? `Block ${name}?` : sheet === "suspend" ? `Suspend ${name}?` : sheet && "booking" in sheet ? "Cancel this booking?" : "Cancel this trip?"}
        onClose={() => setSheet(null)}
      >
        {sheet === "block" && <BlockForm id={p.id} onDone={() => finish("Blocked.")} />}
        {sheet === "suspend" && <SuspendForm id={p.id} onDone={() => finish("Suspended. They can't publish trips or take new passengers.")} />}
        {typeof sheet === "object" && sheet && "booking" in sheet && (
          <CancelBookingForm
            key={sheet.booking.id}
            booking={{ ...sheet.booking, who: name, refund_kobo: sheet.booking.admin_refund_kobo ?? 0 }}
            onDone={() => finish("Booking cancelled.")}
          />
        )}
        {typeof sheet === "object" && sheet && "trip" in sheet && (
          <CancelTripForm key={sheet.trip.id} trip={{ ...sheet.trip, driver_name: name }} onDone={() => finish("Trip cancelled. Refunds are ready for the passengers to withdraw.")} />
        )}
      </Sheet>
    </>
  );
}

function RatingLine({ r }: { r: PersonDetail["ratings"][number] }) {
  return (
    <li>
      <span>
        {r.comment || "No comment"}
        <span className="muted small">
          As a {r.as}, by <PersonLink id={r.from_id} name={r.from_name} />, {when(r.created_at)}
        </span>
      </span>
      <span className="fig">{r.stars} of 5</span>
    </li>
  );
}

function Photo({ name, photo }: { name: string; photo: string | null }) {
  const [url, setUrl] = useState<string | null>(null);
  useEffect(() => {
    if (!photo) return;
    let made: string | null = null;
    let alive = true;
    photoUrl(photo)
      .then((u) => {
        made = u;
        if (alive) setUrl(u);
        else URL.revokeObjectURL(u);
      })
      .catch(() => {}); // the initials stay
    return () => {
      alive = false;
      setUrl(null);
      if (made) URL.revokeObjectURL(made);
    };
  }, [photo]);
  const initials = name.split(/\s+/).map((w) => w[0]).slice(0, 2).join("").toUpperCase();
  return <span className="person-photo">{url ? <img src={url} alt={`Photo of ${name}`} /> : <span aria-hidden>{initials}</span>}</span>;
}
