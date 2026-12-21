// The one screen to open every morning: today's money, what needs a
// decision, the last two weeks, then every naira in and out.
// There are no wallets: money arrives per booking and leaves as a refund or
// a driver payout, so the movements list is the whole story.
import { useState } from "react";
import { Link } from "wouter";
import { api, type Movement, type Overview as Data } from "../api";
import { DayStrip } from "../components/DayStrip";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PersonLink, Status, type Tone } from "../components/ui";
import { money, plural, when } from "../format";
import { useApi, useIsSuper } from "../hooks";

const today = new Intl.DateTimeFormat("en-NG", { weekday: "long", day: "numeric", month: "long", timeZone: "Africa/Lagos" });

export const kindLabel: Record<Movement["kind"], string> = {
  payment: "Booking paid",
  refund: "Refund to passenger",
  payout: "Payout to driver",
};

export const moneyText: Record<Movement["status"], [string, Tone]> = {
  paid: ["Received", "good"],
  part_paid: ["Part paid", "wait"],
  closed: ["Closed, refunded", "plain"],
  ready: ["Not withdrawn yet", "wait"],
  requested: ["Needs approval", "act"],
  queued: ["Sending", "wait"],
  pending: ["Bank processing", "wait"],
  sent: ["Sent", "good"],
  failed: ["Failed", "bad"],
  needs_account: ["Waiting for bank details", "wait"],
};

export const movementColumns: Column<Movement>[] = [
  { key: "kind", header: "Movement", value: (r) => kindLabel[r.kind], phone: "title" },
  { key: "who", header: "Person", value: (r) => r.full_name || r.email, cell: (r) => <PersonLink id={r.user_id} name={r.full_name || r.email} /> },
  { key: "when", header: "When", value: (r) => r.at, cell: (r) => when(r.at), sortable: true },
  {
    key: "status",
    header: "Status",
    value: (r) => moneyText[r.status][0],
    cell: (r) => <Status tone={moneyText[r.status][1]}>{moneyText[r.status][0]}</Status>,
  },
  {
    key: "amount",
    header: "Amount",
    value: (r) => r.amount_kobo,
    cell: (r) =>
      r.kind === "payment" ? <span className="in">+{money(r.amount_kobo)}</span> : <span className="out">-{money(r.amount_kobo)}</span>,
    align: "end",
    phone: "aside",
  },
];

export function Overview() {
  const { data, error, reload } = useApi<Data>("/v1/admin/overview");
  const isSuper = useIsSuper();
  const moves = useApi<{ movements: Movement[] }>("/v1/admin/money");
  const [retrying, setRetrying] = useState<number | null>(null);
  const [retryError, setRetryError] = useState<string | null>(null);

  async function retry(m: Movement) {
    if (!m.transfer_id) return;
    setRetrying(m.transfer_id);
    setRetryError(null);
    try {
      await api(`/v1/admin/transfers/${m.transfer_id}/retry`, { method: "POST" });
      moves.reload();
      reload();
    } catch (e) {
      setRetryError(e instanceof Error ? e.message : "Couldn't retry that transfer.");
    } finally {
      setRetrying(null);
    }
  }

  return (
    <div className="overview">
      <ErrorNote message={error} onRetry={reload} />
      <DaySheet data={data} />
      {data && <NeedsYou data={data} />}

      <section className="section">
        <h2>Fares, last 14 days</h2>
        {data ? <DayStrip days={data.daily} /> : <div className="skeleton block" style={{ height: 160 }} />}
      </section>

      <section className="section facts">
        <div>
          <h2>People</h2>
          <dl>
            <Fact n={data?.people.riders} label="passengers" note={data && `${data.people.new_riders_7d} new this week`} />
            <Fact n={data?.people.verified} label="verified identities" note={data && `${plural(data.people.drivers_approved, "approved driver")}`} />
          </dl>
        </div>
        <div>
          <h2>Trips</h2>
          <dl>
            <Fact n={data?.trips.upcoming} label="published, not yet left" note={data && `${data.trips.departing_today} departing today`} />
            <Fact
              n={data?.trips.completed_7d}
              label="completed this week"
              note={data && `${data.trips.cancelled_7d} cancelled, ${plural(data.trips.seats_released_7d, "seat")} released unpaid`}
            />
          </dl>
        </div>
      </section>

      <section className="section" id="money">
        <h2>Money in and out</h2>
        <ErrorNote message={retryError ?? moves.error} onRetry={moves.error ? moves.reload : undefined} />
        <Table
          label="Money in and out"
          rows={moves.data?.movements}
          loading={moves.loading}
          columns={movementColumns}
          rowKey={(r) => r.id}
          searchPlaceholder="Search by person"
          initialSort={{ key: "when", desc: true }}
          actions={(r) =>
            isSuper && r.status === "failed" ? (
              <button className="secondary" onClick={() => retry(r)} disabled={retrying === r.transfer_id}>
                Retry
              </button>
            ) : null
          }
          empty="No money has moved yet. Booking payments, refunds and driver payouts show up here."
          pageSize={10}
        />
      </section>
    </div>
  );
}

/** Today in one sentence, then where the money is sitting right now. */
function DaySheet({ data }: { data: Data | null }) {
  const m = data?.money;
  return (
    <section className="daysheet" aria-label="Today">
      <p className="daysheet-date">{today.format(new Date())}</p>
      {m ? (
        <>
          <p className="daysheet-lead">
            <span className="fig">{money(m.collected_today_kobo)}</span> paid for bookings today, and{" "}
            <span className="fig">{money(m.gross_today_kobo)}</span> in fares from trips completed.
          </p>
          <dl className="daysheet-rows">
            <Row label="Held for upcoming trips" value={m.held_kobo} />
            <Row label="Approved, not paid yet" value={m.awaiting_kobo} />
            <Row label="Owed to drivers" value={m.payouts_due_kobo} />
            <Row label="Refunds owed" value={m.refunds_due_kobo} />
            <Row label="Our cut, 7 days" value={m.commission_7d_kobo} />
            <Row label="Our cut, 30 days" value={m.commission_30d_kobo} />
          </dl>
        </>
      ) : (
        <div aria-busy="true">
          <span className="skeleton" style={{ width: "80%", height: 40 }} />
          <span className="skeleton" style={{ width: "60%", height: 18, marginTop: 16 }} />
        </div>
      )}
    </section>
  );
}

function Row({ label, value }: { label: string; value: number }) {
  return (
    <div>
      <dt>{label}</dt>
      <dd className="fig">{money(value)}</dd>
    </div>
  );
}

// Backups run nightly, so more than a day and a half without one means they stopped.
const BACKUP_LATE_MS = 36 * 60 * 60 * 1000;

function backupWarning(lastAt: string | null) {
  if (!lastAt) return "Backups aren't set up yet (see docs/backups.md)";
  if (Date.now() - new Date(lastAt).getTime() > BACKUP_LATE_MS) return `No backup since ${when(lastAt)}`;
  return null;
}

function NeedsYou({ data }: { data: Data }) {
  const isSuper = useIsSuper(); // money waits for super admins
  const backup = backupWarning(data.backup.last_at);
  const items = [
    backup && <span key="backup">{backup}</span>,
    data.people.checks_waiting > 0 && (
      <Link key="checks" href="/checks">
        {plural(data.people.checks_waiting, "check")} waiting for review
      </Link>
    ),
    isSuper && data.money.withdrawals_waiting > 0 && (
      <Link key="withdrawals" href="/withdrawals">
        {plural(data.money.withdrawals_waiting, "withdrawal")} waiting for approval
      </Link>
    ),
    isSuper && data.money.transfers_stuck > 0 && (
      <a key="stuck" href="#money">
        {plural(data.money.transfers_stuck, "transfer")} ran out of retries and need a retry
      </a>
    ),
    data.trips.on_the_road > 0 && (
      <Link key="road" href="/trips">
        {plural(data.trips.on_the_road, "trip")} on the road right now
      </Link>
    ),
  ].filter(Boolean);

  return (
    <section className="section needs">
      <h2>Needs you</h2>
      {items.length ? (
        <ul>
          {items.map((it, i) => (
            <li key={i}>{it}</li>
          ))}
        </ul>
      ) : (
        <p className="muted">Nothing needs you right now.</p>
      )}
    </section>
  );
}

function Fact({ n, label, note }: { n?: number; label: string; note?: string | null }) {
  return (
    <div className="fact">
      <dt>
        <span className="fig">{n === undefined ? "–" : n.toLocaleString("en-NG")}</span> {label}
      </dt>
      <dd className="muted">{note ?? " "}</dd>
    </div>
  );
}
