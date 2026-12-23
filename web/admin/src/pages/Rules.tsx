// Commission and refund rules. Anyone on this site can read them; super admins
// change them (the server checks that too). A change only reaches bookings made
// after it: each booking keeps the rules it was made under.
import { useState, type FormEvent } from "react";
import { api } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Sheet } from "../components/ui";
import { date, money } from "../format";
import { useApi, useIsSuper } from "../hooks";
import { draftOf, EXAMPLE_KOBO, MAX_STEPS, refundSplit, same, split, termsOf, within, type Draft, type Rule, type RulesPage, type Terms } from "../fare";

const lateText = (steps: Terms["late_cancel"]) =>
  steps.length === 0 ? "Always everything back" : steps.map((s) => `Under ${within(s.within_minutes)}: ${s.refund_pct}% back`).join(", ");

const columns: Column<Rule>[] = [
  { key: "when", header: "Saved", value: (r) => r.created_at, cell: (r) => date(r.created_at), phone: "title" },
  { key: "by", header: "By", value: (r) => r.created_by_name, cell: (r) => r.created_by_name || "Set up from the server's settings", phone: "detail" },
  { key: "commission", header: "Commission", value: (r) => r.commission_pct, cell: (r) => `${r.commission_pct}%`, align: "end", phone: "aside" },
  { key: "noshow", header: "No-show back", value: (r) => r.no_show_refund_pct, cell: (r) => `${r.no_show_refund_pct}%`, align: "end", phone: "detail" },
  { key: "late", header: "Cancelling late", value: (r) => lateText(r.late_cancel), cell: (r) => <span className="cell-text">{lateText(r.late_cancel)}</span>, phone: "detail" },
];

export function Rules() {
  const isSuper = useIsSuper();
  const rules = useApi<RulesPage>("/v1/admin/rules");
  const [open, setOpen] = useState(false);
  const [done, setDone] = useState<string | null>(null);
  const current = rules.data?.current ?? null;

  return (
    <>
      <PageHead title="Rules">
        {isSuper && rules.data && (
          <button
            onClick={() => {
              setDone(null);
              setOpen(true);
            }}
          >
            Change rules
          </button>
        )}
      </PageHead>
      {done && <p className="toast" role="status">{done}</p>}
      <ErrorNote message={rules.error} onRetry={rules.reload} />
      {rules.data && !current && <p className="muted">No rules are saved yet. The server saves the first ones when it starts.</p>}
      {current && (
        <section className="section">
          <h2>Now</h2>
          <p className="muted">These apply to every new booking. Bookings made before a change keep the rules they were made under.</p>
          <Summary terms={current} />
          <h3 className="rules-sub">An example</h3>
          <Example terms={current} />
          {!isSuper && <p className="muted">Only super admins can change them.</p>}
        </section>
      )}
      <section className="section">
        <h2>Earlier versions</h2>
        <Table label="Rule versions" rows={rules.data?.history} loading={rules.loading} columns={columns} rowKey={(r) => String(r.id)} empty="Nothing saved yet." />
      </section>
      <Sheet open={open} title="Change the rules" onClose={() => setOpen(false)}>
        {open && (
          <Change
            from={current}
            onDone={() => {
              setOpen(false);
              setDone("New rules saved. They apply to bookings made from now on.");
              rules.reload();
            }}
          />
        )}
      </Sheet>
    </>
  );
}

function Summary({ terms }: { terms: Terms }) {
  return (
    <dl className="pairs">
      <dt>Our commission</dt>
      <dd>{terms.commission_pct}% of each fare</dd>
      <dt>A no-show gets back</dt>
      <dd>{terms.no_show_refund_pct}% of the fare</dd>
      <dt>Cancelling late</dt>
      <dd>
        {terms.late_cancel.length === 0 ? (
          "Always everything back"
        ) : (
          <ul className="rules-steps">
            {terms.late_cancel.map((s) => (
              <li key={s.within_minutes}>Under {within(s.within_minutes)} before pickup: {s.refund_pct}% back</li>
            ))}
          </ul>
        )}
      </dd>
    </dl>
  );
}

/** What the rules do to a N10,000 seat, with the same sums as the server. */
function Example({ terms }: { terms: Terms }) {
  const share = (kobo: number) => {
    const [driver, us] = split(kobo, terms.commission_pct);
    return `the driver gets ${money(driver)} and we keep ${money(us)}`;
  };
  const [noShowBack, noShowKept] = refundSplit(EXAMPLE_KOBO, terms.no_show_refund_pct);
  return (
    <ul className="rules-example">
      <li>
        A {money(EXAMPLE_KOBO)} seat, ridden: {share(EXAMPLE_KOBO)}.
      </li>
      {terms.late_cancel.length === 0 && <li>Cancelling late: {money(EXAMPLE_KOBO)} back.</li>}
      {terms.late_cancel.map((s) => {
        const [back, kept] = refundSplit(EXAMPLE_KOBO, s.refund_pct);
        return (
          <li key={s.within_minutes}>
            Cancelling under {within(s.within_minutes)} before pickup: {money(back)} back.{kept > 0 && ` Of the ${money(kept)} kept, ${share(kept)}.`}
          </li>
        );
      })}
      <li>
        A no-show: {money(noShowBack)} back.{noShowKept > 0 && ` Of the ${money(noShowKept)} kept, ${share(noShowKept)}.`}
      </li>
    </ul>
  );
}

/** Two steps: type the new rules, then look at what they do and confirm. */
function Change({ from, onDone }: { from: Terms | null; onDone: () => void }) {
  const [draft, setDraft] = useState<Draft>(() => draftOf(from));
  const [terms, setTerms] = useState<Terms | null>(null); // set once they have looked at the example
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const set = (d: Partial<Draft>) => setDraft((old) => ({ ...old, ...d }));
  const setStep = (i: number, s: Partial<Draft["steps"][number]>) => set({ steps: draft.steps.map((x, j) => (j === i ? { ...x, ...s } : x)) });

  function look(e: FormEvent) {
    e.preventDefault();
    const parsed = termsOf(draft);
    if ("problem" in parsed) return setError(parsed.problem);
    if (from && same(from, parsed.terms)) return setError("These are the rules already. Change something first.");
    setError(null);
    setTerms(parsed.terms);
  }

  async function save() {
    if (!terms) return;
    setBusy(true);
    setError(null);
    try {
      await api("/v1/admin/rules", { body: terms });
      onDone();
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work.");
      setBusy(false);
    }
  }

  if (terms) {
    return (
      <div className="form">
        <p>If you save, new bookings are made under these rules:</p>
        <Summary terms={terms} />
        <h3 className="rules-sub">An example</h3>
        <Example terms={terms} />
        <p className="affected">Bookings already made keep their old rules. Their payouts and refunds don't change.</p>
        <ErrorNote message={error} />
        <button className="big" onClick={save} disabled={busy}>Save the new rules</button>
        <button className="ghost" onClick={() => setTerms(null)} disabled={busy}>Back to editing</button>
      </div>
    );
  }

  return (
    <form className="form" onSubmit={look}>
      <label>
        Our commission, percent of each fare
        <input inputMode="numeric" value={draft.commission} onChange={(e) => set({ commission: e.target.value })} />
      </label>
      <label>
        A no-show gets back, percent of the fare
        <input inputMode="numeric" value={draft.noShow} onChange={(e) => set({ noShow: e.target.value })} />
      </label>
      <fieldset className="rules-steps-edit">
        <legend>Cancelling late</legend>
        <p className="muted small">A passenger who cancels less than this many hours before pickup gets this percent back. Cancelling earlier than every rule gives everything back.</p>
        {draft.steps.map((s, i) => (
          <div className="form-row rules-step" key={i}>
            <label>
              Hours before pickup
              <input inputMode="decimal" value={s.hours} onChange={(e) => setStep(i, { hours: e.target.value })} />
            </label>
            <label>
              Percent back
              <input inputMode="numeric" value={s.pct} onChange={(e) => setStep(i, { pct: e.target.value })} />
            </label>
            <button type="button" className="danger" onClick={() => set({ steps: draft.steps.filter((_, j) => j !== i) })}>
              Remove
            </button>
          </div>
        ))}
        {draft.steps.length < MAX_STEPS && (
          <button type="button" className="secondary" onClick={() => set({ steps: [...draft.steps, { hours: "", pct: "" }] })}>
            Add a rule
          </button>
        )}
      </fieldset>
      <ErrorNote message={error} />
      <button className="big">See an example</button>
    </form>
  );
}
