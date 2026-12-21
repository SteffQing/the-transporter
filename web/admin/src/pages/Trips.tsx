// Trips drivers have published, newest departure first. Admins mostly watch
// here; drivers and passengers do the acting in the apps. An admin can call a
// trip off (a breakdown, a dispute) or take one passenger off it. Both refund
// in full.
import { useState } from "react";
import { api, type AdminTrip, type BookingStatus, type TripBooking, type TripStatus } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, ReasonForm, Segmented, Sheet, Status, type Tone } from "../components/ui";
import { money, plural, when } from "../format";
import { useApi, useIsSuper, useList } from "../hooks";

type Filter = "upcoming" | "in_progress" | "completed" | "cancelled" | "all";

export const tripText: Record<TripStatus, [string, Tone]> = {
  published: ["Upcoming", "act"],
  in_progress: ["On the road", "act"],
  completed: ["Completed", "good"],
  cancelled: ["Cancelled", "bad"],
};

const timeFmt = new Intl.DateTimeFormat("en-NG", { hour: "numeric", minute: "2-digit", hour12: true, timeZone: "Africa/Lagos" });
export const departs = (iso: string) => `${when(iso).replace(/^Today, .*/, "Today")}, ${timeFmt.format(new Date(iso))}`;

const route = (t: AdminTrip) => {
  const first = t.stops[0], last = t.stops.at(-1);
  if (!first || !last) return "No stops";
  const n = t.stops.length - 2;
  const via = n > 0 ? ` via ${n} ${n === 1 ? "stop" : "stops"}` : "";
  return `${first.name} to ${last.name}${via}`;
};

const columns: Column<AdminTrip>[] = [
  { key: "route", header: "Route", value: route, cell: (t) => <span className="cell-text">{route(t)}</span>, phone: "title" },
  { key: "departs", header: "Departs", value: (t) => t.departure_at, cell: (t) => departs(t.departure_at) },
  { key: "driver", header: "Driver", value: (t) => t.driver_name || "No name", cell: (t) => <PersonLink id={t.driver_id} name={t.driver_name} /> },
  {
    key: "seats",
    header: "Seats",
    value: (t) => t.seats_confirmed,
    cell: (t) => `${t.seats_confirmed} of ${t.seats_total}`,
    align: "end",
  },
  {
    key: "status",
    header: "Status",
    value: (t) => tripText[t.status][0],
    cell: (t) => <Status tone={tripText[t.status][1]}>{tripText[t.status][0]}</Status>,
  },
  {
    key: "paid",
    header: "Paid",
    value: (t) => t.paid_kobo,
    cell: (t) => money(t.paid_kobo),
    align: "end",
    phone: "aside",
  },
];
// The reason only matters where cancelled trips are listed.
const withReason: Column<AdminTrip>[] = [...columns.slice(0, -1), { key: "reason", header: "Why cancelled", value: (t) => t.cancel_reason ?? "", phone: "hide" }, columns.at(-1)!];

const filters: Record<Filter, string> = { upcoming: "status=published", in_progress: "status=in_progress", completed: "status=completed", cancelled: "status=cancelled", all: "" };

export function Trips() {
  const [filter, setFilter] = useState<Filter>("upcoming");
  const trips = useList<AdminTrip>("/v1/admin/trips", "trips", (t) => t.id, filters[filter]);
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
            { value: "upcoming", label: "Upcoming" },
            { value: "in_progress", label: "On the road" },
            { value: "completed", label: "Completed" },
            { value: "cancelled", label: "Cancelled" },
            { value: "all", label: "All" },
          ]}
        />
      </PageHead>
      <ErrorNote message={trips.error} onRetry={trips.reload} />
      <Table
        label="Trips"
        list={trips}
        pageSize={50}
        columns={filter === "cancelled" || filter === "all" ? withReason : columns}
        rowKey={(t) => t.id}
        searchPlaceholder="Search by place or driver"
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
      <Sheet open={viewing !== null} title="Bookings" onClose={() => setViewing(null)}>
        {viewing && <Bookings key={viewing.id} trip={viewing} onChange={trips.reload} />}
      </Sheet>
      <Sheet open={cancelling !== null} title="Cancel this trip?" onClose={() => setCancelling(null)}>
        {cancelling && (
          <CancelTripForm
            key={cancelling.id}
            trip={{ ...cancelling, route: route(cancelling) }}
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

/** Calls a trip off after saying what that does. Used here and on a driver's page. */
export function CancelTripForm({ trip, onDone }: {
  trip: { id: string; route: string; departure_at: string; status: TripStatus; paid_kobo: number; driver_name: string };
  onDone: () => void;
}) {
  return (
    <ReasonForm
      label="Reason (passengers and the driver see this)"
      placeholder="The car broke down at Ganaja Junction."
      button="Cancel trip and refund passengers"
      onSubmit={async (reason) => {
        await api(`/v1/admin/trips/${trip.id}/cancel`, { body: { reason } });
        onDone();
      }}
    >
      <p>
        {trip.route}, {departs(trip.departure_at)}, driven by {trip.driver_name || "a driver with no name"}.
      </p>
      <p>
        Every passenger who paid gets a full refund ({money(trip.paid_kobo)} in total) and the driver isn't paid.
        {trip.status === "in_progress" && " This trip is already on the road."} This can't be undone.
      </p>
    </ReasonForm>
  );
}

/** Takes one passenger off a trip, after showing exactly what goes back to them. Used here and on their page. */
export function CancelBookingForm({ booking: b, onDone }: {
  booking: { id: string; status: BookingStatus; seats: number; amount_kobo: number; refund_kobo: number; who: string; route: string; board_at: string };
  onDone: () => void;
}) {
  return (
    <ReasonForm
      label="Reason (the passenger and the driver can see this)"
      placeholder="They called to say they are ill."
      button={b.refund_kobo > 0 ? `Cancel booking and refund ${money(b.refund_kobo)}` : "Cancel booking"}
      onSubmit={async (reason) => {
        await api(`/v1/admin/bookings/${b.id}/cancel`, { body: { reason, refund_kobo: b.refund_kobo } });
        onDone();
      }}
    >
      <p>
        {b.who}, {plural(b.seats, "seat")}. {b.route}, {departs(b.board_at)}.
      </p>
      <p>
        {b.refund_kobo === 0
          ? "They haven't paid, so there is nothing to refund."
          : b.status === "confirmed"
            ? `They get back the full fare, ${money(b.refund_kobo)}, and the driver isn't paid for them. It is theirs to withdraw, and a super admin approves that withdrawal as usual.`
            : `They have sent ${money(b.refund_kobo)} of ${money(b.amount_kobo)} so far. All of it goes back to them.`}{" "}
        We tell them and the driver. This can't be undone.
      </p>
    </ReasonForm>
  );
}

export const bookingText: Record<BookingStatus, [string, Tone]> = {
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

/** Everyone on a trip. Take one off, or give a no-show their fee back after a dispute. */
function Bookings({ trip, onChange }: { trip: AdminTrip; onChange: () => void }) {
  const isSuper = useIsSuper();
  const bookings = useApi<{ bookings: TripBooking[] }>(`/v1/admin/trips/${trip.id}/bookings`);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [cancelling, setCancelling] = useState<TripBooking | null>(null);
  const [done, setDone] = useState<string | null>(null);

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

  if (cancelling) {
    return (
      <>
        <button className="ghost back" onClick={() => setCancelling(null)}>Back to all bookings</button>
        <CancelBookingForm
          booking={{
            ...cancelling,
            who: cancelling.passenger_name,
            route: `${cancelling.board.name} to ${cancelling.alight.name}`,
            board_at: cancelling.board.at,
            refund_kobo: cancelling.admin_refund_kobo ?? 0,
          }}
          onDone={() => {
            setCancelling(null);
            setDone("Booking cancelled.");
            bookings.reload();
            onChange();
          }}
        />
      </>
    );
  }

  return (
    <>
      <p className="muted small">
        {route(trip)}, {departs(trip.departure_at)}
      </p>
      {done && <p className="toast" role="status">{done}</p>}
      <ErrorNote message={error ?? bookings.error} onRetry={bookings.reload} />
      <Table
        label="Bookings"
        stacked
        rows={bookings.data?.bookings}
        loading={bookings.loading}
        rowKey={(b) => b.id}
        columns={[
          { key: "who", header: "Passenger", value: (b) => b.passenger_name, cell: (b) => <PersonLink id={b.passenger_id} name={b.passenger_name} />, phone: "title" },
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
          typeof b.admin_refund_kobo === "number" ? (
            <button className="ghost danger" onClick={() => (setDone(null), setCancelling(b))}>Cancel booking</button>
          ) : isSuper && b.status === "no_show" && b.no_show_fee_kobo > 0 ? (
            <button className="ghost" onClick={() => refundFee(b)} disabled={busy === b.id}>
              Refund the {money(b.no_show_fee_kobo)} fee
            </button>
          ) : null
        }
        empty="Nobody has asked to join this trip."
      />
      <p className="muted small">
        Refunding a no-show fee is for when the passenger was there after all. The driver keeps what they were paid.
        {!isSuper && " Only a super admin can do it."}
      </p>
    </>
  );
}
