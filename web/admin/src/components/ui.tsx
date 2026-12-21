// Small shared pieces. Anything used by more than one page lives here.
import { useEffect, useRef, useState, type FormEvent, type ReactNode } from "react";
import { Link } from "wouter";

/** good = verified/confirmed (green), act = you can act (blue), wait = pending (slate), bad = problem (red). */
export type Tone = "good" | "act" | "wait" | "bad" | "plain";

/** Status word with a shape (dot, ring, square, dash), so it never relies on colour alone. */
export function Status({ tone, children }: { tone: Tone; children: ReactNode }) {
  return (
    <span className={`status status-${tone}`}>
      <span className="status-mark" aria-hidden /> {children}
    </span>
  );
}

/** Pick one of a few options (filters). */
export function Segmented<V extends string>({
  value,
  options,
  onChange,
  label,
}: {
  value: V;
  options: { value: V; label: string; count?: number }[];
  onChange: (v: V) => void;
  label: string;
}) {
  return (
    <div className="segmented" role="radiogroup" aria-label={label}>
      {options.map((o) => (
        <button key={o.value} role="radio" aria-checked={value === o.value} onClick={() => onChange(o.value)}>
          {o.label}
          {o.count !== undefined && <span className="segmented-count">{o.count}</span>}
        </button>
      ))}
    </div>
  );
}

/** Bottom sheet on phones, side panel on desktop. Built on <dialog> for focus and Esc handling. */
export function Sheet({ open, title, onClose, children }: { open: boolean; title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) d.showModal();
    if (!open && d.open) d.close();
  }, [open]);
  return (
    <dialog ref={ref} className="sheet" onClose={onClose} onClick={(e) => e.target === ref.current && onClose()}>
      <div className="sheet-body">
        <header className="sheet-head">
          <h2>{title}</h2>
          <button className="ghost" onClick={onClose}>
            Close
          </button>
        </header>
        {children}
      </div>
    </dialog>
  );
}

/** A name that opens the person's page. Use it wherever a name is shown. */
export function PersonLink({ id, name }: { id: string; name: string }) {
  return (
    <Link href={`/people/${id}`} className="person-link">
      {name || "No name yet"}
    </Link>
  );
}

/** A required reason and one button that does it. Say what will happen in children. */
export function ReasonForm({ label, placeholder, button, onSubmit, children }: {
  label: string;
  placeholder: string;
  button: string;
  onSubmit: (reason: string) => Promise<void>;
  children: ReactNode;
}) {
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await onSubmit(reason.trim());
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work.");
      setBusy(false);
    }
  }

  return (
    <form className="form" onSubmit={submit}>
      {children}
      <label>
        {label}
        <textarea required rows={2} maxLength={300} value={reason} onChange={(e) => setReason(e.target.value)} placeholder={placeholder} />
      </label>
      <ErrorNote message={error} />
      <button className="big" disabled={busy || !reason.trim()}>{button}</button>
    </form>
  );
}

export function PageHead({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <header className="page-head">
      <h1>{title}</h1>
      {children}
    </header>
  );
}

export function ErrorNote({ message, onRetry }: { message: string | null; onRetry?: () => void }) {
  if (!message) return null;
  return (
    <p className="error-note" role="alert">
      {message}
      {onRetry && (
        <button className="ghost" onClick={onRetry}>
          Try again
        </button>
      )}
    </p>
  );
}
