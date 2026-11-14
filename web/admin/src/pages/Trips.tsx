import { useMemo, useState } from "react";
import type { Point, Trip, TripStatus } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Segmented, Status } from "../components/ui";
import { money, when } from "../format";
import { useApi } from "../hooks";

type Filter = "open" | "completed" | "cancelled" | "all";

const OPEN: TripStatus[] = ["requested", "matched", "driver_arrived", "in_progress"];

const statusText: Record<TripStatus, string> = {
  requested: "Finding driver",
  matched: "Driver on the way",
  driver_arrived: "At pickup",
  in_progress: "On the road",
  completed: "Completed",
  cancelled: "Cancelled",
};

const tone = (s: TripStatus) => (s === "completed" ? "good" : s === "cancelled" ? "bad" : "wait");

export function Trips() {
  const [filter, setFilter] = useState<Filter>("open");
  const trips = useApi<{ trips: Trip[] }>("/v1/admin/trips");
  const points = useApi<{ points: Point[] }>("/v1/admin/pickup-points");

  const name = useMemo(() => {
    const byId = new Map(points.data?.points.map((p) => [p.id, p.name]));
    return (id: number) => byId.get(id) ?? `Point ${id}`;
  }, [points.data]);

  const columns = useMemo<Column<Trip>[]>(
    () => [
      {
        key: "route",
        header: "Route",
        value: (t) => `${name(t.pickup_point_id)} to ${name(t.dropoff_point_id)}`,
        phone: "title",
      },
      { key: "when", header: "Requested", value: (t) => t.requested_at, cell: (t) => when(t.requested_at), sortable: true },
      { key: "seats", header: "Seats", value: (t) => t.seats, align: "end" },
      { key: "pay", header: "Payment", value: (t) => t.payment_method },
      {
        key: "status",
        header: "Status",
        value: (t) => statusText[t.status],
        cell: (t) => <Status tone={tone(t.status)}>{statusText[t.status]}</Status>,
      },
      { key: "reason", header: "Why cancelled", value: (t) => t.cancel_reason ?? "", phone: "hide" },
      { key: "fare", header: "Fare", value: (t) => t.fare_kobo, cell: (t) => money(t.fare_kobo), align: "end", sortable: true, phone: "aside" },
    ],
    [name],
  );

  const all = trips.data?.trips;
  const rows = all?.filter((t) =>
    filter === "all" ? true : filter === "open" ? OPEN.includes(t.status) : t.status === filter,
  );
  const count = (f: Filter) => all?.filter((t) => (f === "open" ? OPEN.includes(t.status) : t.status === f)).length;

  return (
    <>
      <PageHead title="Trips">
        <Segmented
          label="Show"
          value={filter}
          onChange={setFilter}
          options={[
            { value: "open", label: "Live", count: count("open") },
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
        columns={columns}
        rowKey={(t) => t.id}
        searchPlaceholder="Search by place"
        initialSort={{ key: "when", desc: true }}
        empty={filter === "open" ? "No trips on the road right now." : "No trips here yet."}
      />
      <p className="muted small">Showing the latest 100 trips.</p>
    </>
  );
}
