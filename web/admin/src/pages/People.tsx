import { useState } from "react";
import { api, type Driver, type Person } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, Segmented, Sheet, Status } from "../components/ui";
import { when } from "../format";
import { SuspendForm } from "../components/restrict";
import { useApi } from "../hooks";

type View = "pending" | "drivers" | "riders";

export const driverTone = { approved: "good", pending: "wait", suspended: "bad" } as const;
export const driverText = { approved: "Approved", pending: "Waiting", suspended: "Suspended" } as const;

const driverColumns: Column<Driver>[] = [
  { key: "name", header: "Driver", value: (d) => `${d.full_name || "No name yet"} ${d.phone ?? ""}`, cell: (d) => <><PersonLink id={d.user_id} name={d.full_name} /><span className="cell-note">{d.phone}</span></>, phone: "title", sortable: true },
  {
    key: "vehicle",
    header: "Vehicle",
    value: (d) => `${d.vehicle_color} ${d.vehicle_make} ${d.vehicle_model} ${d.plate_number}`.trim(),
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
  { key: "applied", header: "Applied", value: (d) => d.created_at, cell: (d) => when(d.created_at), sortable: true },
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
  { key: "name", header: "Passenger", value: (p) => p.full_name || p.email, cell: (p) => <PersonLink id={p.id} name={p.full_name || p.email} />, phone: "title", sortable: true },
  { key: "email", header: "Email", value: (p) => p.email, phone: "hide" },
  { key: "phone", header: "Phone", value: (p) => p.phone ?? "" },
  { key: "trips", header: "Trips", value: (p) => p.trips, align: "end", sortable: true },
  { key: "joined", header: "Joined", value: (p) => p.created_at, cell: (p) => when(p.created_at), sortable: true },
  { key: "bank", header: "Bank details", value: (p) => (p.bank_on_file ? "Added" : "Not added"), phone: "hide" },
  {
    key: "ready",
    header: "Status",
    value: (p) => readiness(p)[0],
    cell: (p) => <Status tone={readiness(p)[1]}>{readiness(p)[0]}</Status>,
    sortable: true,
    phone: "aside",
  },
];

export function People() {
  const [view, setView] = useState<View>("pending");
  const drivers = useApi<{ drivers: Driver[] }>("/v1/admin/drivers");
  const riders = useApi<{ users: Person[] }>("/v1/admin/users?role=rider");
  const [busy, setBusy] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  const [suspending, setSuspending] = useState<Driver | null>(null);

  const all = drivers.data?.drivers;
  const pending = all?.filter((d) => d.status === "pending");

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

  const driverActions = (d: Driver) => (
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
  );

  return (
    <>
      <PageHead title="People">
        <Segmented
          label="Show"
          value={view}
          onChange={setView}
          options={[
            { value: "pending", label: "Waiting", count: pending?.length },
            { value: "drivers", label: "Drivers", count: all?.length },
            { value: "riders", label: "Passengers", count: riders.data?.users.length },
          ]}
        />
      </PageHead>
      <ErrorNote message={actionError ?? drivers.error ?? riders.error} />

      {view === "riders" ? (
        <Table
          label="Passengers"
          rows={riders.data?.users}
          loading={riders.loading}
          columns={riderColumns}
          rowKey={(p) => p.id}
          searchPlaceholder="Filter this list"
          initialSort={{ key: "joined", desc: true }}
          empty="No passengers yet. They appear here after their first sign-in."
        />
      ) : (
        <Table
          label={view === "pending" ? "Drivers waiting for approval" : "Drivers"}
          rows={view === "pending" ? pending : all}
          loading={drivers.loading}
          columns={driverColumns}
          rowKey={(d) => d.user_id}
          searchPlaceholder="Filter this list"
          initialSort={{ key: "applied", desc: view !== "pending" }}
          actions={driverActions}
          empty={view === "pending" ? "No one is waiting. Drivers are approved automatically once their three checks pass." : "No drivers yet."}
        />
      )}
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
