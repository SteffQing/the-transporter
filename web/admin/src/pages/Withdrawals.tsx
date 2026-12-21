// Money people have asked for. Nothing leaves until someone here has looked at
// it: approving sends exactly what is on screen to exactly the account shown.
import { useState } from "react";
import { api, type Withdrawal } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, Sheet } from "../components/ui";
import { money, plural, when } from "../format";
import { useApi, useIsSuper } from "../hooks";

const columns: Column<Withdrawal>[] = [
  { key: "who", header: "Person", value: (w) => w.full_name || w.email, cell: (w) => <PersonLink id={w.user_id} name={w.full_name || w.email} />, phone: "title", sortable: true },
  { key: "what", header: "For", value: (w) => summary(w) },
  { key: "when", header: "Asked", value: (w) => w.requested_at, cell: (w) => when(w.requested_at), sortable: true },
  { key: "amount", header: "Amount", value: (w) => w.total_kobo, cell: (w) => money(w.total_kobo), align: "end", phone: "aside", sortable: true },
];

function summary(w: Withdrawal) {
  const refunds = w.items.filter((i) => i.kind === "refund").length;
  const payouts = w.items.length - refunds;
  return [refunds && plural(refunds, "refund"), payouts && plural(payouts, "trip payout")].filter(Boolean).join(", ");
}

export function Withdrawals() {
  const isSuper = useIsSuper();
  const queue = useApi<{ withdrawals: Withdrawal[] }>("/v1/admin/withdrawals");
  const [open, setOpen] = useState<Withdrawal | null>(null);
  const [done, setDone] = useState<string | null>(null);

  return (
    <>
      <PageHead title="Withdrawals" />
      {done && <p className="toast" role="status">{done}</p>}
      <ErrorNote message={queue.error} onRetry={queue.reload} />
      <Table
        label="Withdrawals waiting for approval"
        rows={queue.data?.withdrawals}
        loading={queue.loading}
        columns={columns}
        rowKey={(w) => w.user_id}
        initialSort={{ key: "when" }}
        actions={(w) => <button onClick={() => (setDone(null), setOpen(w))}>{isSuper ? "Review" : "View"}</button>}
        empty="Nothing to approve. When someone withdraws a refund or a trip payout, it waits here first."
      />
      <Sheet open={open !== null} title={open ? open.full_name || open.email : ""} onClose={() => setOpen(null)}>
        {open && (
          <Review
            key={open.user_id + open.requested_at}
            w={open}
            onDone={(msg) => {
              setOpen(null);
              setDone(msg);
              queue.reload();
            }}
          />
        )}
      </Sheet>
    </>
  );
}

function Review({ w, onDone }: { w: Withdrawal; onDone: (msg: string) => void }) {
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const isSuper = useIsSuper();
  const ids = w.items.map((i) => i.id);

  async function send(path: "approve" | "send-back", body: unknown, msg: string) {
    setBusy(true);
    setError(null);
    try {
      await api(`/v1/admin/withdrawals/${w.user_id}/${path}`, { body });
      onDone(msg);
    } catch (e) {
      setError(e instanceof Error ? e.message : "That didn't work.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="review">
      <dl>
        <dt>To</dt>
        <dd>{w.last4 ? w.bank_name : "No bank account saved"}</dd>
        {w.last4 && (
          <>
            <dt>Account number</dt>
            <dd className="fig">{w.account_number ?? `Ending ${w.last4}`}</dd>
          </>
        )}
        {w.account_name && (
          <>
            <dt>Account name</dt>
            <dd>{w.account_name}</dd>
          </>
        )}
        <dt>Email</dt>
        <dd>{w.email}</dd>
        {w.phone && (
          <>
            <dt>Phone</dt>
            <dd>{w.phone}</dd>
          </>
        )}
        <dt>Total</dt>
        <dd className="fig">{money(w.total_kobo)}</dd>
      </dl>

      <ol className="review-steps">
        {w.items.map((i) => (
          <li key={i.id}>
            <strong>
              {i.kind === "refund" ? "Refund" : "Trip payout"}, <span className="fig">{money(i.amount_kobo)}</span>
            </strong>
            {i.fare_kobo !== null && ` of ${money(i.fare_kobo)} in fares`}
            {i.route && <div>{i.route}</div>}
            {i.reason && <div className="small muted">{i.reason}</div>}
          </li>
        ))}
      </ol>

      <ErrorNote message={error} />
      {!isSuper && <p className="muted">Only a super admin can approve this or send it back.</p>}
      {isSuper && <div className="review-actions">
        <button
          className="big"
          disabled={busy || !w.account_updated_at}
          onClick={() => send("approve", { transfer_ids: ids, account_updated_at: w.account_updated_at }, `Approved. ${money(w.total_kobo)} is being sent.`)}
        >
          Approve and send {money(w.total_kobo)}
        </button>
        <label className="form" style={{ gap: 6 }}>
          <span className="small muted">If something's wrong, say what. They'll see it and can ask again:</span>
          <textarea rows={2} maxLength={300} value={note} onChange={(e) => setNote(e.target.value)} placeholder="We're still checking this trip with the driver. Please ask again tomorrow." />
        </label>
        <button className="danger" disabled={busy || !note.trim()} onClick={() => send("send-back", { transfer_ids: ids, note }, "Sent back. The money is still theirs and they can ask again.")}>
          Send back
        </button>
      </div>}
    </div>
  );
}
