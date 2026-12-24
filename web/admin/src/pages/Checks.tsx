// Identity and vehicle checks waiting for a person: manual NIN uploads (or
// Ninja checks it flagged for review), licences and vehicles, checked on the
// free official sites. Uploads are deleted by the server once decided.
import { useEffect, useState } from "react";
import { api, fileUrl, type Check, type CheckKind } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, Sheet, Status } from "../components/ui";
import { when } from "../format";
import { useApi } from "../hooks";

export const checkText: Record<CheckKind, string> = { nin: "Identity (NIN)", licence: "Driver's licence", vehicle: "Vehicle" };

// How to verify each kind, with the official page one tap away and the
// values to type ready to copy. (Those sites are old server forms, so
// another site can't fill them in; copy and paste is the fastest honest route.)
type Step = { text: string; link?: { href: string; label: string }; copy?: { label: string; value?: string }[] };

const FRSC_LICENCE = "https://ndlverification.frsc.gov.ng/verify";
const FRSC_PLATE = "https://nvis.frsc.gov.ng/VehicleManagement/VerifyPlateNo";
const NIID = "https://askniid.org/VerifyPolicy.aspx";

function stepsFor(c: Check): Step[] {
  const d = c.details;
  switch (c.kind) {
    case "nin":
      if (d.provider === "ninja")
        return [
          { text: "Ninja couldn't decide on its own. Find this verification in your Ninja dashboard (the selfie is kept there for 7 days).", copy: [{ label: "Verification ID", value: d.verification_id }] },
          { text: `Face match score: ${d.face_score ?? "not scored"} (85 passes). Compare the selfie with the NIN photo and the account name.` },
          { text: "Approve if it's clearly the same person. Otherwise reject and ask them to try again in good light." },
        ];
      return [
        { text: "Open NIMC's MobileID app on your phone and choose Scan an ID, then scan the QR code on the NIN slip below." },
        { text: "The NIN, photo and name NIMC shows must match the NIN here, the selfie and the account name.", copy: [{ label: "NIN", value: c.nin }] },
        { text: "Reject if the QR doesn't scan, or the photo or name doesn't match." },
      ];
    case "licence":
      return [
        {
          text: "Open FRSC's licence verification portal (sign in with the team account) and check the licence. It asks for the RID number printed on the licence, so read it off the photo.",
          link: { href: FRSC_LICENCE, label: "Open FRSC licence check" },
          copy: [{ label: "Licence number", value: d.licence_number }, { label: "Date of birth", value: d.date_of_birth }],
        },
        { text: "The name must match the account and the licence photo, and the licence must not be expired." },
        { text: "If the page is down, the driver can text NDL Status and the licence number to 33811 and send you a screenshot." },
      ];
    case "vehicle":
      return [
        { text: "Check the plate on FRSC's NVIS page: make, model and colour must match the photos.", link: { href: FRSC_PLATE, label: "Open FRSC plate check" }, copy: [{ label: "Plate", value: d.plate_number }] },
        {
          text: "Check insurance on NIID with the plate (or policy number). Not found means the certificate is fake.",
          link: { href: NIID, label: "Open NIID policy check" },
          copy: [{ label: "Plate", value: d.plate_number }, { label: "Policy number", value: d.insurance_policy }],
        },
        { text: "Ownership proof must name the driver, or include the owner's signed authorisation." },
        { text: "The back photo must show the plate clearly." },
      ];
  }
}

function CopyValue({ label, value }: { label: string; value: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button
      className="copy"
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(value);
          setCopied(true);
          setTimeout(() => setCopied(false), 1500);
        } catch {
          /* clipboard blocked: the value is visible to select by hand */
        }
      }}
    >
      <span className="small muted">{label}</span> <span className="fig">{value}</span>{" "}
      <span className="copy-hint">{copied ? "Copied" : "Copy"}</span>
    </button>
  );
}

const fileLabel = (name: string) => name.replace(/\.\w+$/, "").replaceAll("_", " ");

export function Checks() {
  const queue = useApi<{ checks: Check[] }>("/v1/admin/checks");
  const [open, setOpen] = useState<Check | null>(null);
  const [done, setDone] = useState<string | null>(null);

  const columns: Column<Check>[] = [
    { key: "who", header: "Person", value: (c) => c.full_name || c.email, cell: (c) => <PersonLink id={c.user_id} name={c.full_name || c.email} />, phone: "title", sortable: true },
    { key: "kind", header: "Check", value: (c) => checkText[c.kind], sortable: true },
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
      <Sheet open={open !== null} title={open ? `${checkText[open.kind]}: ${open.full_name || open.email}` : ""} onClose={() => setOpen(null)}>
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
        {stepsFor(check).map((st) => (
          <li key={st.text}>
            {st.text}
            {(st.link || st.copy) && (
              <div className="step-tools">
                {st.link && (
                  <a className="step-link" href={st.link.href} target="_blank" rel="noreferrer">
                    {st.link.label}
                  </a>
                )}
                {st.copy?.filter((c) => c.value).map((c) => <CopyValue key={c.label} label={c.label} value={c.value!} />)}
              </div>
            )}
          </li>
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
