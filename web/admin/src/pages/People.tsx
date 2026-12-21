// Everyone on the platform, newest first: drivers, passengers, and the drivers
// whose passengers aren't happy.
import { useState } from "react";
import { api, type Driver, type LowRated, type Person } from "../api";
import { SuspendForm } from "../components/restrict";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, Segmented, Sheet, Status } from "../components/ui";
import { plural, when } from "../format";
import { useApi, useList } from "../hooks";

type View = "pending" | "drivers" | "riders" | "low";

export const driverTone = { approved: "good", pending: "wait", suspended: "bad" } as const;
export const driverText = { approved: "Approved", pending: "Waiting", suspended: "Suspended" } as const;

const driverColumns: Column<Driver>[] = [
  { key: "name", header: "Driver", value: (d) => d.full_name, cell: (d) => <><PersonLink id={d.user_id} name={d.full_name} /><span className="cell-note">{d.phone}</span></>, phone: "title" },
  {
    key: "vehicle",
    header: "Vehicle",
    value: (d) => d.plate_number,
    cell: (d) => (
      <>
        {`${d.vehicle_color} ${d.vehicle_make} ${d.vehicle_model}`.trim()}
        <span className="cell-note">{d.plate_number}</span>
      </>
    ),
  },
  {
    key: "checks",
    header: "Checks passed",
    value: (d) => [d.id_verified, d.licence_verified, d.vehicle_verified].filter(Boolean).length,
    cell: (d) => {
      const missing = [!d.id_verified && "NIN", !d.licence_verified && "licence", !d.vehicle_verified && "vehicle"].filter(Boolean);
      return missing.length ? `Waiting on ${missing.join(", ")}` : "All three";
    },
  },
  { key: "applied", header: "Applied", value: (d) => d.created_at, cell: (d) => when(d.created_at) },
  {
    key: "status",
    header: "Status",
    value: (d) => driverText[d.status],
    cell: (d) => <Status tone={driverTone[d.status]}>{driverText[d.status]}</Status>,
    phone: "aside",
  },
];

// Ready to book = identity verified. Bank details are optional (refunds wait for them).
const readiness = (p: Person) =>
  p.blocked ? (["Blocked", "bad"] as const) : p.verified ? (["Verified", "good"] as const) : (["Not verified", "wait"] as const);

const riderColumns: Column<Person>[] = [
  { key: "name", header: "Passenger", value: (p) => p.full_name || p.email, cell: (p) => <PersonLink id={p.id} name={p.full_name || p.email} />, phone: "title" },
  { key: "email", header: "Email", value: (p) => p.email, phone: "hide" },
  { key: "phone", header: "Phone", value: (p) => p.phone ?? "" },
  { key: "trips", header: "Trips", value: (p) => p.trips, cell: (p) => plural(p.trips, "trip"), align: "end" },
  { key: "joined", header: "Joined", value: (p) => p.created_at, cell: (p) => when(p.created_at) },
  { key: "bank", header: "Bank details", value: (p) => (p.bank_on_file ? "Added" : "Not added"), phone: "hide" },
  {
    key: "ready",
    header: "Status",
    value: (p) => readiness(p)[0],
    cell: (p) => <Status tone={readiness(p)[1]}>{readiness(p)[0]}</Status>,
    phone: "aside",
  },
];

export function People() {
  const [view, setView] = useState<View>("pending");
  return (
    <>
      <PageHead title="People">
        <Segmented
          label="Show"
          value={view}
          onChange={setView}
          options={[
            { value: "pending", label: "Waiting" },
            { value: "drivers", label: "Drivers" },
            { value: "riders", label: "Passengers" },
            { value: "low", label: "Low ratings" },
          ]}
        />
      </PageHead>
      {view === "riders" ? <Riders /> : view === "low" ? <LowRatings /> : <Drivers key={view} waiting={view === "pending"} />}
    </>
  );
}

function Riders() {
  const riders = useList<Person>("/v1/admin/users", "users", (p) => p.id, "role=rider");
  return (
    <>
      <ErrorNote message={riders.error} onRetry={riders.reload} />
      <Table
        label="Passengers"
        list={riders}
        pageSize={50}
        columns={riderColumns}
        rowKey={(p) => p.id}
        searchPlaceholder="Search passengers"
        empty="No passengers yet. They appear here after their first sign-in."
      />
    </>
  );
}

function Drivers({ waiting }: { waiting: boolean }) {
  const drivers = useList<Driver>("/v1/admin/drivers", "drivers", (d) => d.user_id, waiting ? "status=pending" : "");
  const [busy, setBusy] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [suspending, setSuspending] = useState<Driver | null>(null);

  async function approve(d: Driver) {
    setBusy(d.user_id);
    setActionError(null);
    try {
      await api(`/v1/admin/drivers/${d.user_id}/approve`, { method: "POST" });
      drivers.reload();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : "That didn't work.");
    } finally {
      setBusy(null);
    }
  }

  return (
    <>
      <ErrorNote message={actionError ?? drivers.error} onRetry={actionError ? undefined : drivers.reload} />
      <Table
        label={waiting ? "Drivers waiting for approval" : "Drivers"}
        list={drivers}
        pageSize={50}
        columns={driverColumns}
        rowKey={(d) => d.user_id}
        searchPlaceholder={waiting ? "Search who is waiting" : "Search drivers"}
        actions={(d) => (
          <>
            {d.status !== "approved" && (
              <button onClick={() => approve(d)} disabled={busy === d.user_id}>
                {d.status === "suspended" ? "Lift suspension" : "Approve"}
              </button>
            )}
            {d.status !== "suspended" && (
              <button className="ghost danger" onClick={() => setSuspending(d)}>
                Suspend
              </button>
            )}
          </>
        )}
        empty={waiting ? "No one is waiting. Drivers are approved automatically once their three checks pass." : "No drivers yet."}
      />
      <Sheet open={suspending !== null} title={`Suspend ${suspending?.full_name || "this driver"}?`} onClose={() => setSuspending(null)}>
        {suspending && (
          <SuspendForm
            key={suspending.user_id}
            id={suspending.user_id}
            onDone={() => {
              setSuspending(null);
              drivers.reload();
            }}
          />
        )}
      </Sheet>
    </>
  );
}

const lowColumns: Column<LowRated>[] = [
  { key: "name", header: "Driver", value: (d) => `${d.full_name} ${d.phone ?? ""}`, cell: (d) => <><PersonLink id={d.user_id} name={d.full_name} /><span className="cell-note">{d.phone}</span></>, phone: "title" },
  { key: "plate", header: "Plate", value: (d) => d.plate_number },
  { key: "count", header: "Ratings", value: (d) => d.ratings, cell: (d) => plural(d.ratings, "rating"), sortable: true, align: "end" },
  {
    key: "status",
    header: "Status",
    value: (d) => (d.blocked ? "Blocked" : driverText[d.status]),
    cell: (d) => <Status tone={d.blocked ? "bad" : driverTone[d.status]}>{d.blocked ? "Blocked" : driverText[d.status]}</Status>,
  },
  // Two decimals: 3.96 must not look like the 4.0 that keeps a driver off this list.
  { key: "rating", header: "Average", value: (d) => d.rating, cell: (d) => <span className="fig">{(Math.floor(d.rating * 100) / 100).toFixed(2)}</span>, sortable: true, align: "end", phone: "aside" },
];

function LowRatings() {
  const low = useApi<{ drivers: LowRated[] }>("/v1/admin/drivers/low-rated");
  return (
    <>
      <ErrorNote message={low.error} onRetry={low.reload} />
      <p className="muted">Drivers under 4.0 with at least 5 ratings from passengers, lowest first. Open one to read what passengers wrote.</p>
      <Table label="Drivers with low ratings" rows={low.data?.drivers} loading={low.loading} columns={lowColumns} rowKey={(d) => d.user_id} empty="No driver is under 4.0 right now." />
    </>
  );
}
