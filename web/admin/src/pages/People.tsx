import { useState } from "react";
import { api, type Driver, type Person } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Segmented, Status } from "../components/ui";
import { money, when } from "../format";
import { useApi } from "../hooks";

type View = "pending" | "drivers" | "riders";

const driverTone = { approved: "good", pending: "wait", suspended: "bad" } as const;
const driverText = { approved: "Approved", pending: "Waiting", suspended: "Suspended" } as const;

const driverColumns: Column<Driver>[] = [
  { key: "name", header: "Driver", value: (d) => d.full_name || "No name yet", phone: "title", sortable: true },
  { key: "phone", header: "Phone", value: (d) => d.phone ?? "" },
  {
    key: "vehicle",
    header: "Vehicle",
    value: (d) => `${d.vehicle_color} ${d.vehicle_make} ${d.vehicle_model}`.trim(),
  },
  { key: "plate", header: "Plate", value: (d) => d.plate_number, sortable: true },
  { key: "applied", header: "Applied", value: (d) => d.created_at, cell: (d) => when(d.created_at), sortable: true },
  {
    key: "status",
    header: "Status",
    value: (d) => driverText[d.status],
    cell: (d) => <Status tone={driverTone[d.status]}>{driverText[d.status]}</Status>,
    phone: "aside",
  },
];

const riderColumns: Column<Person>[] = [
  { key: "name", header: "Rider", value: (p) => p.full_name || p.email, phone: "title", sortable: true },
  { key: "email", header: "Email", value: (p) => p.email, phone: "hide" },
  { key: "phone", header: "Phone", value: (p) => p.phone ?? "" },
  { key: "trips", header: "Trips", value: (p) => p.trips, align: "end", sortable: true },
  { key: "joined", header: "Joined", value: (p) => p.created_at, cell: (p) => when(p.created_at), sortable: true },
  { key: "balance", header: "Wallet", value: (p) => p.balance_kobo, cell: (p) => money(p.balance_kobo), align: "end", sortable: true, phone: "aside" },
];

export function People() {
  const [view, setView] = useState<View>("pending");
  const drivers = useApi<{ drivers: Driver[] }>("/v1/admin/drivers");
  const riders = useApi<{ users: Person[] }>("/v1/admin/users?role=rider");
  const [busy, setBusy] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  const all = drivers.data?.drivers;
  const pending = all?.filter((d) => d.status === "pending");

  async function decide(d: Driver, to: "approve" | "suspend") {
    setBusy(d.user_id);
    setActionError(null);
    try {
      await api(`/v1/admin/drivers/${d.user_id}/${to}`, { method: "POST" });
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
        <button onClick={() => decide(d, "approve")} disabled={busy === d.user_id}>
          Approve
        </button>
      )}
      {d.status !== "suspended" && (
        <button className="ghost danger" onClick={() => decide(d, "suspend")} disabled={busy === d.user_id}>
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
            { value: "riders", label: "Riders", count: riders.data?.users.length },
          ]}
        />
      </PageHead>
      <ErrorNote message={actionError ?? drivers.error ?? riders.error} />

      {view === "riders" ? (
        <Table
          label="Riders"
          rows={riders.data?.users}
          loading={riders.loading}
          columns={riderColumns}
          rowKey={(p) => p.id}
          searchPlaceholder="Search riders"
          initialSort={{ key: "joined", desc: true }}
          empty="No riders yet. They appear here after their first sign-in."
        />
      ) : (
        <Table
          label={view === "pending" ? "Drivers waiting for approval" : "Drivers"}
          rows={view === "pending" ? pending : all}
          loading={drivers.loading}
          columns={driverColumns}
          rowKey={(d) => d.user_id}
          searchPlaceholder="Search name, phone or plate"
          initialSort={{ key: "applied", desc: view !== "pending" }}
          actions={driverActions}
          empty={view === "pending" ? "No one is waiting. New driver applications land here." : "No drivers yet."}
        />
      )}
    </>
  );
}
