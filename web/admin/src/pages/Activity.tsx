// What admins did, latest first. Written by the server together with each
// action, and nobody can change it. Super admins see all of it here; a person's
// page shows the part that concerns them.
import type { Activity as Entry } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink } from "../components/ui";
import { date, money } from "../format";
import { useList } from "../hooks";
import { departs } from "./Trips";

const checks: Record<string, string> = { nin: "identity", licence: "driver's licence", vehicle: "vehicle" };
const role = (r: string) => (r === "super_admin" ? "super admin" : "admin");

// One for each action in backend/internal/activity.
const words: Record<string, (a: Entry) => string> = {
  "check.approved": (a) => `Approved ${checks[a.detail] ?? a.detail} check`,
  "check.rejected": (a) => `Rejected ${checks[a.detail] ?? a.detail} check`,
  "driver.approved": () => "Approved driver",
  "driver.suspended": () => "Suspended driver",
  "driver.unsuspended": () => "Lifted suspension",
  "person.blocked": () => "Blocked",
  "person.unblocked": () => "Unblocked",
  "trip.cancelled": () => "Cancelled trip",
  "booking.cancelled": () => "Cancelled booking",
  "no_show.refunded": () => "Refunded no-show fee",
  "withdrawal.approved": () => "Approved withdrawal",
  "withdrawal.sent_back": () => "Sent withdrawal back",
  "withdrawal.retried": () => "Retried transfer",
  "payouts.approval": (a) => (a.detail === "auto" ? "Turned on automatic approval of withdrawals" : "Turned off automatic approval of withdrawals"),
  "admin.added": (a) => `Added as ${role(a.detail)}`,
  "admin.changed": (a) => `Role changed to ${role(a.detail)}`,
  "admin.removed": () => "Removed as admin",
  "money.downloaded": (a) => `Downloaded money, ${a.detail.split(" to ").map(date).join(" to ")}`,
  "rules.changed": (a) => `Changed the fare rules: ${a.detail}`,
};

/** named: whether to show who an entry is about. */
export const activityColumns = (named: (a: Entry) => boolean): Column<Entry>[] => [
  {
    key: "what",
    header: "What",
    value: (a) => (words[a.action] ?? (() => a.action))(a),
    cell: (a) => (
      <span className="cell-text">
        {(words[a.action] ?? (() => a.action))(a)}
        {a.person_id && named(a) && (
          <>
            : <PersonLink id={a.person_id} name={a.person_name ?? ""} />
          </>
        )}
        {a.route && <span className="cell-note">{a.route}</span>}
      </span>
    ),
    phone: "title",
  },
  { key: "why", header: "Why", value: (a) => a.reason, cell: (a) => a.reason && <span className="cell-text">{a.reason}</span> },
  { key: "by", header: "Admin", value: (a) => a.admin_name, cell: (a) => <span>By {a.admin_name}</span> },
  { key: "when", header: "When", value: (a) => a.at, cell: (a) => departs(a.at) },
  { key: "amount", header: "Amount", value: (a) => a.amount_kobo, cell: (a) => (a.amount_kobo ? money(a.amount_kobo) : ""), align: "end", phone: "aside" },
];

const columns = activityColumns(() => true);

export function Activity() {
  const log = useList<Entry>("/v1/admin/activity", "activity", (a) => String(a.id));
  return (
    <>
      <PageHead title="Activity" />
      <ErrorNote message={log.error} onRetry={log.reload} />
      <Table
        label="Activity"
        list={log}
        pageSize={50}
        columns={columns}
        rowKey={(a) => String(a.id)}
        searchPlaceholder="Search by name or reason"
        empty="Nothing yet. Every approval, block, cancellation and refund by an admin shows up here."
      />
    </>
  );
}
