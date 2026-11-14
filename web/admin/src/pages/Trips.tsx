// Trips drivers have published, newest departure first. Admins watch here;
// drivers and passengers do the acting in the apps.
import { useMemo, useState } from "react";
import type { AdminTrip, TripStatus } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Segmented, Status, type Tone } from "../components/ui";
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
        empty={
          filter === "upcoming"
            ? "No upcoming trips. They appear here as soon as a driver publishes one."
            : filter === "in_progress"
              ? "No trips on the road right now."
              : "No trips here yet."
        }
      />
      <p className="muted small">Showing the latest 100 trips.</p>
    </>
  );
}
