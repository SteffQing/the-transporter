// Trips drivers have published, newest departure first. Admins mostly watch
// here; drivers and passengers do the acting in the apps. The one admin
// action is calling a trip off (a breakdown, a dispute), which refunds
// every paid passenger.
import { useMemo, useState, type FormEvent } from "react";
import { api, type AdminTrip, type BookingStatus, type TripBooking, type TripStatus } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Segmented, Sheet, Status, type Tone } from "../components/ui";
import { money, when } from "../format";
import { useApi } from "../hooks";

type Filter = "upcoming" | "in_progress" | "completed" | "cancelled" | "all";

const statusText: Record<TripStatus, [string, Tone]> = {
  published: ["Upcoming", "act"],
  in_progress: ["On the road", "act"],
  completed: ["Completed", "good"],
  cancelled: ["Cancelled", "bad"],
};

const timeFmt = new Intl.DateTimeFormat("en-NG", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Africa/Lagos" });
const departs = (iso: string) => `${when(iso).replace(/^Today, .*/, "Today")}, ${timeFmt.format(new Date(iso))}`;

const route = (t: AdminTrip) => {
  const first = t.stops[0], last = t.stops.at(-1);
  if (!first || !last) return "No stops";
  const n = t.stops.length - 2;
  const via = n > 0 ? ` via ${n} ${n === 1 ? "stop" : "stops"}` : "";
  return `${first.name} to ${last.name}${via}`;
};

const columns: Column<AdminTrip>[] = [
  { key: "route", header: "Route", value: route, phone: "title" },
  { key: "departs", header: "Departs", value: (t) => t.departure_at, cell: (t) => departs(t.departure_at), sortable: true },
  { key: "driver", header: "Driver", value: (t) => t.driver_name || "No name" },
  {
    key: "seats",
    header: "Seats",
    value: (t) => t.seats_confirmed,
    cell: (t) => `${t.seats_confirmed} of ${t.seats_total}`,
    align: "end",
    sortable: true,
  },
  {
    key: "status",
    header: "Status",
    value: (t) => statusText[t.status][0],
    cell: (t) => <Status tone={statusText[t.status][1]}>{statusText[t.status][0]}</Status>,
  },
  {
    key: "paid",
    header: "Paid",
    value: (t) => t.paid_kobo,
    cell: (t) => money(t.paid_kobo),
    align: "end",
    sortable: true,
    phone: "aside",
  },
];

export function Trips() {
  const [filter, setFilter] = useState<Filter>("upcoming");
  const trips = useApi<{ trips: AdminTrip[] }>("/v1/admin/trips");

  const all = trips.data?.trips;
  const match = (t: AdminTrip, f: Filter) => (f === "all" ? true : f === "upcoming" ? t.status === "published" : t.status === f);
  const rows = useMemo(() => all?.filter((t) => match(t, filter)), [all, filter]);
  // The reason only matters where cancelled trips are listed.
  const cols = useMemo<Column<AdminTrip>[]>(
    () =>
      filter === "cancelled" || filter === "all"
        ? [...columns.slice(0, -1), { key: "reason", header: "Why cancelled", value: (t) => t.cancel_reason ?? "", phone: "hide" }, columns.at(-1)!]
        : columns,
    [filter],
  );
  const count = (f: Filter) => all?.filter((t) => match(t, f)).length;
  const [cancelling, setCancelling] = useState<AdminTrip | null>(null);
  const [viewing, setViewing] = useState<AdminTrip | null>(null);

  return (
    <>
      <PageHead title="Trips">
        <Segmented
          label="Show"
          value={filter}
          onChange={setFilter}
          options={[
            { value: "upcoming", label: "Upcoming", count: count("upcoming") },
            { value: "in_progress", label: "On the road", count: count("in_progress") },
            { value: "completed", label: "Completed" },
            { value: "cancelled", label: "Cancelled" },
            { value: "all", label: "All" },
          ]}
        />
      </PageHead>
      <ErrorNote message={trips.error} onRetry={trips.reload} />
      <Table
        label="Trips"
        rows={rows}
        loading={trips.loading}
        columns={cols}
        rowKey={(t) => t.id}
        searchPlaceholder="Search by place or driver"
        initialSort={{ key: "departs", desc: filter !== "upcoming" }}
        actions={(t) => (
          <>
            <button className="ghost" onClick={() => setViewing(t)}>
              Bookings
            </button>
            {(t.status === "published" || t.status === "in_progress") && (
              <button className="ghost danger" onClick={() => setCancelling(t)}>
                Cancel trip
              </button>
            )}
          </>
        )}
        empty={
          filter === "upcoming"
            ? "No upcoming trips. They appear here as soon as a driver publishes one."
            : filter === "in_progress"
              ? "No trips on the road right now."
              : "No trips here yet."
        }
      />
      <p className="muted small">Showing the latest 100 trips.</p>
      <Sheet open={viewing !== null} title="Bookings" onClose={() => setViewing(null)}>
        {viewing && <Bookings key={viewing.id} trip={viewing} />}
      </Sheet>
      <Sheet open={cancelling !== null} title="Cancel this trip?" onClose={() => setCancelling(null)}>
        {cancelling && (
          <CancelForm
            key={cancelling.id}
            trip={cancelling}
            onDone={() => {
              setCancelling(null);
              trips.reload();
            }}
          />
        )}
      </Sheet>
    </>
  );
}

function CancelForm({ trip, onDone }: { trip: AdminTrip; onDone: () => void }) {
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await api(`/v1/admin/trips/${trip.id}/cancel`, { body: { reason: reason.trim() } });
      onDone();
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work.");
      setBusy(false);
    }
  }

  return (
    <form className="form" onSubmit={submit}>
      <p>
        {route(trip)}, {departs(trip.departure_at)}, driven by {trip.driver_name || "a driver with no name"}.
      </p>
      <p>
        Every passenger who paid gets a full refund ({money(trip.paid_kobo)} in total) and the driver isn't paid.
        {trip.status === "in_progress" && " This trip is already on the road."} This can't be undone.
      </p>
      <label>
        Reason (passengers and the driver see this)
        <textarea
          required
          rows={2}
          maxLength={300}
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder="The car broke down at Ganaja Junction."
        />
      </label>
      <ErrorNote message={error} />
      <button className="big" disabled={busy || !reason.trim()}>
        Cancel trip and refund passengers
      </button>
    </form>
  );
}

const bookingText: Record<BookingStatus, [string, Tone]> = {
  pending: ["Waiting for driver", "wait"],
  approved: ["Approved, not paid", "wait"],
  confirmed: ["Paid", "act"],
  completed: ["Completed", "good"],
  no_show: ["Didn't show up", "bad"],
  cancelled: ["Cancelled", "bad"],
  declined: ["Declined", "plain"],
  released: ["Not paid in time", "plain"],
  expired: ["Expired", "plain"],
};

function bookingNote(b: TripBooking) {
  if (b.status === "no_show") {
    return b.no_show_fee_kobo > 0
      ? `${money(b.no_show_fee_kobo)} of ${money(b.amount_kobo)} kept, the rest refunded`
      : "Fee refunded by support";
  }
  if (b.status === "confirmed") return b.boarded_at ? "On board" : b.no_show_at ? "Driver reported a no-show" : "Not on board yet";
  if (b.status === "cancelled") return b.cancel_reason ?? "";
  return "";
}

/** Everyone on a trip. The one action: give a no-show their fee back after a dispute. */
function Bookings({ trip }: { trip: AdminTrip }) {
  const bookings = useApi<{ bookings: TripBooking[] }>(`/v1/admin/trips/${trip.id}/bookings`);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function refundFee(b: TripBooking) {
    setBusy(b.id);
    setError(null);
    try {
      await api(`/v1/admin/bookings/${b.id}/refund-no-show-fee`, { method: "POST" });
      bookings.reload();
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work.");
    } finally {
      setBusy(null);
    }
  }

  return (
    <>
      <p className="muted small">
        {route(trip)}, {departs(trip.departure_at)}
      </p>
      <ErrorNote message={error ?? bookings.error} onRetry={bookings.reload} />
      <Table
        label="Bookings"
        rows={bookings.data?.bookings}
        loading={bookings.loading}
        rowKey={(b) => b.id}
        columns={[
          { key: "who", header: "Passenger", value: (b) => b.passenger_name, phone: "title" },
          { key: "stops", header: "From and to", value: (b) => `${b.board.name} to ${b.alight.name}`, phone: "detail" },
          {
            key: "status",
            header: "Status",
            value: (b) => bookingText[b.status][0],
            cell: (b) => <Status tone={bookingText[b.status][1]}>{bookingText[b.status][0]}</Status>,
          },
          { key: "note", header: "", value: bookingNote, phone: "detail" },
          { key: "fare", header: "Fare", value: (b) => b.amount_kobo, cell: (b) => money(b.amount_kobo), align: "end", phone: "aside" },
        ]}
        actions={(b) =>
          b.status === "no_show" &&
          b.no_show_fee_kobo > 0 && (
            <button className="ghost" onClick={() => refundFee(b)} disabled={busy === b.id}>
              Refund the {money(b.no_show_fee_kobo)} fee
            </button>
          )
        }
        empty="Nobody has asked to join this trip."
      />
      <p className="muted small">
        Refunding a no-show fee is for when the passenger was there after all. The driver keeps what they were paid.
      </p>
    </>
  );
}
