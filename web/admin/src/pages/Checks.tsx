// Identity and vehicle checks, reviewed by hand with free official tools.
// Uploads are deleted by the server as soon as a check is decided.
import { useEffect, useState } from "react";
import { api, fileUrl, type Check, type CheckKind } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Sheet, Status } from "../components/ui";
import { when } from "../format";
import { useApi } from "../hooks";

const kindLabel: Record<CheckKind, string> = { nin: "Identity (NIN)", licence: "Driver's licence", vehicle: "Vehicle" };

// How to verify each kind for free. Shown next to the uploads.
const steps: Record<CheckKind, string[]> = {
  nin: [
    "Open NIMC's MobileID app on your phone and choose Scan an ID.",
    "Scan the QR code on the NIN slip image below.",
    "Check that the NIN, photo and name NIMC shows match the NIN below, the selfie and the account name.",
    "Reject if the QR doesn't scan, or the photo or name doesn't match.",
  ],
  licence: [
    "Open FRSC's app and check the licence number below.",
    "The name and status must match the account and the licence photo, and the licence must be valid.",
  ],
  vehicle: [
    "Check the plate on FRSC's app: make and model must match the photos.",
    "Check insurance on askniid.org with the plate or policy number. Not found means the certificate is fake.",
    "Ownership proof must name the driver, or include the owner's signed authorisation.",
    "The back photo must show the plate clearly.",
  ],
};

const fileLabel = (name: string) => name.replace(/\.\w+$/, "").replaceAll("_", " ");

export function Checks() {
  const queue = useApi<{ checks: Check[] }>("/v1/admin/checks");
  const [open, setOpen] = useState<Check | null>(null);
  const [done, setDone] = useState<string | null>(null);

  const columns: Column<Check>[] = [
    { key: "who", header: "Person", value: (c) => c.full_name || c.email, phone: "title", sortable: true },
    { key: "kind", header: "Check", value: (c) => kindLabel[c.kind], sortable: true },
    { key: "when", header: "Sent", value: (c) => c.submitted_at, cell: (c) => when(c.submitted_at), sortable: true },
    { key: "status", header: "Status", value: () => "Waiting", cell: () => <Status tone="wait">Waiting for review</Status>, phone: "aside" },
  ];

  return (
    <>
      <PageHead title="Checks" />
      {done && <p className="toast" role="status">{done}</p>}
      <ErrorNote message={queue.error} onRetry={queue.reload} />
      <Table
        label="Checks waiting for review"
        rows={queue.data?.checks}
        loading={queue.loading}
        columns={columns}
        rowKey={(c) => String(c.id)}
        initialSort={{ key: "when" }}
        actions={(c) => <button onClick={() => (setDone(null), setOpen(c))}>Review</button>}
        empty="Nothing to review. New identity and vehicle uploads land here, oldest first."
      />
      <Sheet open={open !== null} title={open ? `${kindLabel[open.kind]}: ${open.full_name || open.email}` : ""} onClose={() => setOpen(null)}>
        {open && (
          <Review
            check={open}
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

function Review({ check, onDone }: { check: Check; onDone: (msg: string) => void }) {
  const [urls, setUrls] = useState<Record<string, string>>({});
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    const made: string[] = [];
    Promise.all(
      check.files.map(async (f) => {
        const u = await fileUrl(check.id, f);
        made.push(u);
        return [f, u] as const;
      }),
    )
      .then((pairs) => alive && setUrls(Object.fromEntries(pairs)))
      .catch((e: Error) => alive && setError(e.message));
    return () => {
      alive = false;
      made.forEach(URL.revokeObjectURL); // don't leave identity images in memory
    };
  }, [check]);

  async function decide(approve: boolean) {
    setBusy(true);
    setError(null);
    try {
      await api(`/v1/admin/checks/${check.id}/${approve ? "approve" : "reject"}`, { body: approve ? {} : { note } });
      onDone(approve ? "Approved. The uploads have been deleted." : "Rejected. They'll see your note and can try again.");
    } catch (e) {
      setError(e instanceof Error ? e.message : "That didn't work.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="review">
      <dl>
        <dt>Account name</dt>
        <dd>{check.full_name || "Not set"}</dd>
        <dt>Email</dt>
        <dd>{check.email}</dd>
        {check.phone && (
          <>
            <dt>Phone</dt>
            <dd>{check.phone}</dd>
          </>
        )}
        {check.nin && (
          <>
            <dt>NIN</dt>
            <dd className="fig">{check.nin}</dd>
          </>
        )}
        {Object.entries(check.details).map(([k, v]) => (
          <div key={k} style={{ display: "contents" }}>
            <dt>{fileLabel(k)}</dt>
            <dd>{v}</dd>
          </div>
        ))}
      </dl>

      <ol className="review-steps">
        {steps[check.kind].map((s) => (
          <li key={s}>{s}</li>
        ))}
      </ol>

      <div className="review-files">
        {check.files.map((f) => (
          <figure key={f}>
            {urls[f] ? (
              f.endsWith(".pdf") ? (
                <a href={urls[f]} target="_blank" rel="noreferrer">Open PDF</a>
              ) : (
                <a href={urls[f]} target="_blank" rel="noreferrer" aria-label={`Open ${fileLabel(f)} full size`}>
                  <img src={urls[f]} alt={fileLabel(f)} />
                </a>
              )
            ) : (
              <span className="skeleton block" style={{ aspectRatio: "4 / 3", height: "auto" }} />
            )}
            <figcaption>{fileLabel(f)}</figcaption>
          </figure>
        ))}
      </div>

      <ErrorNote message={error} />
      <div className="review-actions">
        <button className="big" onClick={() => decide(true)} disabled={busy}>Approve</button>
        <label className="form" style={{ gap: 6 }}>
          <span className="small muted">If something's wrong, say what to fix:</span>
          <textarea rows={2} value={note} onChange={(e) => setNote(e.target.value)} placeholder="The NIN slip QR code doesn't scan. Upload a clearer photo." />
        </label>
        <button className="danger" onClick={() => decide(false)} disabled={busy || !note.trim()}>Reject</button>
      </div>
    </div>
  );
}
