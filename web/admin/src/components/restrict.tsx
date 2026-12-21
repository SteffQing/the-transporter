// Suspending a driver and blocking a person: what it does, what it leaves
// alone, and a reason that stays on their page.
import { api, type PersonDetail } from "../api";
import { departs } from "../pages/Trips";
import { money, plural } from "../format";
import { useApi } from "../hooks";
import { ErrorNote, ReasonForm } from "./ui";

const live = {
  trips: (p: PersonDetail) => p.trips.filter((t) => t.status === "published" || t.status === "in_progress"),
  bookings: (p: PersonDetail) => p.bookings.filter((b) => b.status === "pending" || b.status === "approved" || b.status === "confirmed"),
};

function ComingTrips({ p }: { p: PersonDetail }) {
  const trips = live.trips(p);
  if (!trips.length) return <p>They have no upcoming trips.</p>;
  return (
    <div className="affected">
      <strong>{plural(trips.length, "upcoming trip")} will stay up, but nobody new can book {trips.length === 1 ? "it" : "them"}:</strong>
      <ul>
        {trips.map((t) => (
          <li key={t.id}>
            {t.route}, {departs(t.departure_at)}. {plural(t.seats_confirmed, "seat")} paid, {money(t.paid_kobo)}.
          </li>
        ))}
      </ul>
      <p className="small">
        People who already have a seat keep it, and can still pay for it. If a trip shouldn't go, cancel it from their page: that refunds everyone.
      </p>
    </div>
  );
}

function ComingBookings({ p }: { p: PersonDetail }) {
  const bookings = live.bookings(p);
  if (!bookings.length) return <p>They have no upcoming bookings.</p>;
  return (
    <div className="affected">
      <strong>{plural(bookings.length, "booking")} they already have will stay:</strong>
      <ul>
        {bookings.map((b) => (
          <li key={b.id}>
            {b.route}, {departs(b.board_at)}. {plural(b.seats, "seat")}, {money(b.amount_kobo)}
            {b.status === "confirmed" ? " paid" : ", not paid yet"}.
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Loads the person first: the button only shows once what it affects is on screen. */
function usePerson(id: string) {
  const person = useApi<PersonDetail>(`/v1/admin/people/${id}`);
  const waiting = person.error ? (
    <ErrorNote message={person.error} onRetry={person.reload} />
  ) : (
    <div className="skeleton block" style={{ height: 160 }} aria-busy="true" />
  );
  return { p: person.data, waiting };
}

export function SuspendForm({ id, onDone }: { id: string; onDone: () => void }) {
  const { p, waiting } = usePerson(id);
  if (!p) return waiting;
  return (
    <ReasonForm
      label="Reason (kept on their page, only admins see it)"
      placeholder="The insurance certificate turned out to be fake."
      button="Suspend driver"
      onSubmit={async (reason) => {
        await api(`/v1/admin/drivers/${id}/suspend`, { body: { reason } });
        onDone();
      }}
    >
      <p>They can't publish trips or take new passengers until someone lifts it. They can still book seats and withdraw their money.</p>
      <ComingTrips p={p} />
    </ReasonForm>
  );
}

export function BlockForm({ id, onDone }: { id: string; onDone: () => void }) {
  const { p, waiting } = usePerson(id);
  if (!p) return waiting;
  return (
    <ReasonForm
      label="Reason (kept on their page, only admins see it)"
      placeholder="Two drivers reported the same fight."
      button="Block this person"
      onSubmit={async (reason) => {
        await api(`/v1/admin/people/${id}/block`, { body: { reason } });
        onDone();
      }}
    >
      <p>
        They can't book, publish trips, take new passengers or become a driver. The app tells them to contact support. They can still withdraw money that is
        theirs.
      </p>
      <ComingBookings p={p} />
      {live.trips(p).length > 0 && <ComingTrips p={p} />}
    </ReasonForm>
  );
}
