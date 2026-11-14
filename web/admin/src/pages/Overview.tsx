// The one screen to open every morning: money first, then what needs a
// decision, then the shape of the last two weeks.
import { Link } from "wouter";
import type { LedgerEntry, Overview as Data } from "../api";
import { DayStrip } from "../components/DayStrip";
import { Table, type Column } from "../components/Table";
import { ErrorNote } from "../components/ui";
import { money, plural, signedMoney, when } from "../format";
import { useApi } from "../hooks";

const today = new Intl.DateTimeFormat("en-NG", { weekday: "long", day: "numeric", month: "long", timeZone: "Africa/Lagos" });

const kindLabel: Record<LedgerEntry["kind"], string> = {
  topup: "Wallet top-up",
  ride_charge: "Ride paid",
  driver_earning: "Driver earning",
  payout: "Paid out to driver",
  refund: "Refund",
};

const ledgerColumns: Column<LedgerEntry>[] = [
  { key: "kind", header: "Movement", value: (r) => kindLabel[r.kind], phone: "title" },
  { key: "who", header: "Account", value: (r) => r.email },
  { key: "when", header: "When", value: (r) => r.created_at, cell: (r) => when(r.created_at) },
  {
    key: "amount",
    header: "Amount",
    value: (r) => r.amount_kobo,
    cell: (r) => <span className={r.amount_kobo < 0 ? "out" : "in"}>{signedMoney(r.amount_kobo)}</span>,
    align: "end",
    phone: "aside",
  },
];

export function Overview() {
  const { data, error, loading, reload } = useApi<Data>("/v1/admin/overview");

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
            <Fact n={data?.people.riders} label="riders" note={data && `${data.people.new_riders_7d} new this week`} />
            <Fact n={data?.people.drivers_approved} label="approved drivers" note={data && `${data.people.drivers_online} online now`} />
          </dl>
        </div>
        <div>
          <h2>Trips this week</h2>
          <dl>
            <Fact n={data?.trips.completed_7d} label="completed" note={data && `${data.money.cash_share_7d_pct}% of fares paid in cash`} />
            <Fact n={data?.trips.cancelled_7d} label="cancelled" note={data && `${data.trips.no_drivers_7d} found no driver`} />
          </dl>
        </div>
      </section>

      <section className="section">
        <h2>Latest money movements</h2>
        <Table
          label="Latest money movements"
          rows={data?.ledger}
          loading={loading}
          columns={ledgerColumns}
          rowKey={(r) => String(r.id)}
          empty="No money has moved yet. Top-ups and ride payments show up here."
          pageSize={8}
        />
      </section>
    </div>
  );
}

/** The signature block: today's takings written out like a conductor's day sheet. */
function DaySheet({ data }: { data: Data | null }) {
  const m = data?.money;
  return (
    <section className="daysheet" aria-label="Today">
      <span className="stripes wide" aria-hidden />
      <p className="daysheet-date">{today.format(new Date())}</p>
      {m ? (
        <>
          <p className="daysheet-lead">
            <span className="fig">{money(m.gross_today_kobo)}</span> in fares from{" "}
            <span className="fig">{plural(data.daily.at(-1)?.trips ?? 0, "completed trip")}</span> so far.
          </p>
          <dl className="daysheet-rows">
            <div>
              <dt>Held for riders</dt>
              <dd className="fig">{money(m.wallet_float_kobo)}</dd>
            </div>
            <div>
              <dt>Owed to drivers</dt>
              <dd className="fig">{money(m.driver_owed_kobo)}</dd>
            </div>
            <div>
              <dt>Our cut, 7 days</dt>
              <dd className="fig">{money(m.commission_7d_kobo)}</dd>
            </div>
            <div>
              <dt>Topped up today</dt>
              <dd className="fig">{money(m.topups_today_kobo)}</dd>
            </div>
          </dl>
        </>
      ) : (
        <div aria-busy="true">
          <span className="skeleton on-yellow" style={{ width: "80%", height: 40 }} />
          <span className="skeleton on-yellow" style={{ width: "60%", height: 18, marginTop: 16 }} />
        </div>
      )}
    </section>
  );
}

function NeedsYou({ data }: { data: Data }) {
  const items = [
    data.people.drivers_pending > 0 && (
      <Link key="drivers" href="/people">
        {plural(data.people.drivers_pending, "driver")} waiting for approval
      </Link>
    ),
    data.trips.open_now > 0 && (
      <Link key="open" href="/trips">
        {plural(data.trips.open_now, "trip")} in progress right now
      </Link>
    ),
    data.trips.no_drivers_7d > 0 && (
      <Link key="unmet" href="/people">
        {plural(data.trips.no_drivers_7d, "request")} this week found no driver nearby
      </Link>
    ),
  ].filter(Boolean);

  return (
    <section className="section needs">
      <h2>Needs you</h2>
      {items.length ? <ul>{items.map((it, i) => <li key={i}>{it}</li>)}</ul> : <p className="muted">Nothing needs you right now.</p>}
    </section>
  );
}

function Fact({ n, label, note }: { n?: number; label: string; note?: string | null }) {
  return (
    <div className="fact">
      <dt>
        <span className="fig">{n === undefined ? "–" : n.toLocaleString("en-NG")}</span> {label}
      </dt>
      <dd className="muted">{note ?? " "}</dd>
    </div>
  );
}
