// Where passengers and drivers are busy, and where people looked for a ride and
// found none. Read-only. The server keeps places and days only, never who
// searched, and deletes searches after 90 days.
import { useState } from "react";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Segmented } from "../components/ui";
import { date, plural } from "../format";
import { useApi } from "../hooks";

type Days = "7" | "30" | "90";

type BusyRoute = { from: string; to: string; trips: number; seats: number; paid_bookings: number };
type Unmet = { from: string; to: string; times: number; latest_date: string };
type Report = {
  days: number;
  busiest: BusyRoute[];
  unmet: Unmet[];
  totals: { searches: number; no_ride: number };
};

const busyColumns: Column<BusyRoute>[] = [
  { key: "route", header: "Route", value: (r) => `${r.from} to ${r.to}`, cell: (r) => <span className="cell-text">{r.from} to {r.to}</span>, phone: "title" },
  { key: "trips", header: "Trips", value: (r) => r.trips, align: "end", sortable: true },
  { key: "bookings", header: "Paid bookings", value: (r) => r.paid_bookings, align: "end", sortable: true },
  { key: "seats", header: "Seats booked", value: (r) => r.seats, align: "end", sortable: true, phone: "aside" },
];

const unmetColumns: Column<Unmet>[] = [
  { key: "route", header: "Looked for", value: (u) => `${u.from} to ${u.to}`, cell: (u) => <span className="cell-text">{u.from} to {u.to}</span>, phone: "title" },
  { key: "times", header: "Times", value: (u) => u.times, align: "end", sortable: true, phone: "aside" },
  { key: "latest", header: "Latest day wanted", value: (u) => u.latest_date, cell: (u) => date(u.latest_date), sortable: true },
];

export function Routes() {
  const [days, setDays] = useState<Days>("30");
  const report = useApi<Report>(`/v1/admin/routes?days=${days}`);
  const data = report.data;
  const window = `the last ${days} days`;

  return (
    <>
      <PageHead title="Routes">
        <Segmented
          label="Period"
          value={days}
          onChange={setDays}
          options={[
            { value: "7", label: "7 days" },
            { value: "30", label: "30 days" },
            { value: "90", label: "90 days" },
          ]}
        />
      </PageHead>
      <ErrorNote message={report.error} onRetry={report.reload} />
      <p className="muted small">
        {data
          ? `In ${window}, ${plural(data.totals.searches, "search")} and ${plural(data.totals.no_ride, "search")} found no ride.`
          : "Loading."}{" "}
        Only places and days are kept, never who searched, and for 90 days.
      </p>

      <section className="section">
        <h2>Busiest routes</h2>
        <p className="muted small">Trips drivers published and seats passengers paid for in {window}, by where the trip starts and ends. Cancelled trips are left out.</p>
        <Table
          label="Busiest routes"
          rows={data?.busiest}
          loading={report.loading}
          columns={busyColumns}
          rowKey={(r) => `${r.from}\n${r.to}`}
          pageSize={20}
          empty="No trips or bookings in this period yet."
        />
      </section>

      <section className="section">
        <h2>Searches with no ride</h2>
        <p className="muted small">Places passengers searched in {window} where no trip was found. Drivers could be asked to publish these.</p>
        <Table
          label="Searches with no ride"
          rows={data?.unmet}
          loading={report.loading}
          columns={unmetColumns}
          rowKey={(u) => `${u.from}\n${u.to}`}
          pageSize={20}
          empty="Every search in this period found a ride."
        />
      </section>
    </>
  );
}
