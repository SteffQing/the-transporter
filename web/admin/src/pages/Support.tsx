// Conversations people start from Support in the app. Waiting ones come first.
import { useState } from "react";
import { api, type Case, type CaseThread } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Sheet, Status } from "../components/ui";
import { when } from "../format";
import { useApi } from "../hooks";

const columns: Column<Case>[] = [
  { key: "who", header: "Person", value: (c) => c.full_name || c.email, phone: "title" },
  { key: "about", header: "About", value: (c) => c.about ?? "Something else" },
  { key: "last", header: "Last message", value: (c) => (c.last_from_us ? "You: " : "") + (c.last_message.length > 80 ? c.last_message.slice(0, 80) + "…" : c.last_message) },
  { key: "when", header: "When", value: (c) => c.updated_at, cell: (c) => when(c.updated_at) },
  { key: "status", header: "Status", value: (c) => state(c).label, cell: (c) => <Status tone={state(c).tone}>{state(c).label}</Status>, phone: "aside" },
];

function state(c: Case) {
  if (c.status === "closed") return { tone: "plain", label: "Closed" } as const;
  return c.last_from_us ? ({ tone: "good", label: "Answered" } as const) : ({ tone: "act", label: "Needs an answer" } as const);
}

export function Support() {
  const queue = useApi<{ cases: Case[] }>("/v1/admin/cases");
  const [open, setOpen] = useState<Case | null>(null);

  return (
    <>
      <PageHead title="Support" />
      <ErrorNote message={queue.error} onRetry={queue.reload} />
      <Table
        label="Support cases"
        rows={queue.data?.cases}
        loading={queue.loading}
        columns={columns}
        rowKey={(c) => String(c.id)}
        actions={(c) => <button onClick={() => setOpen(c)}>Open</button>}
        empty="No messages yet. When someone writes from Support in the app, it shows here."
      />
      <Sheet open={open !== null} title={open ? open.full_name || open.email : ""} onClose={() => setOpen(null)}>
        {open && (
          <Thread
            key={open.id}
            id={open.id}
            onChange={queue.reload}
            onClosed={() => {
              setOpen(null);
              queue.reload();
            }}
          />
        )}
      </Sheet>
    </>
  );
}

function Thread({ id, onChange, onClosed }: { id: number; onChange: () => void; onClosed: () => void }) {
  const thread = useApi<CaseThread>(`/v1/admin/cases/${id}`);
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function run(work: () => Promise<void>) {
    setBusy(true);
    setError(null);
    try {
      await work();
    } catch (e) {
      setError(e instanceof Error ? e.message : "That didn't work.");
    } finally {
      setBusy(false);
    }
  }

  const t = thread.data;
  return (
    <div className="review">
      <ErrorNote message={thread.error} onRetry={thread.reload} />
      {t && (
        <>
          <dl>
            <dt>About</dt>
            <dd>{t.case.about ?? "Something else"}</dd>
            <dt>Email</dt>
            <dd>{t.case.email}</dd>
            {t.case.phone && (
              <>
                <dt>Phone</dt>
                <dd>{t.case.phone}</dd>
              </>
            )}
          </dl>
          <ol className="thread">
            {t.messages.map((m) => (
              <li key={m.id} className={m.from_us ? "from-us" : undefined}>
                <p>{m.body}</p>
                <span className="small muted">
                  {m.from_us ? "Us" : t.case.full_name || "Them"}, {when(m.created_at)}
                </span>
              </li>
            ))}
          </ol>
          <ErrorNote message={error} />
          <div className="review-actions">
            <label className="form" style={{ gap: 6 }}>
              <span className="small muted">They get a notification when you reply:</span>
              <textarea rows={4} maxLength={2000} value={text} onChange={(e) => setText(e.target.value)} />
            </label>
            <button
              className="big"
              disabled={busy || !text.trim()}
              onClick={() =>
                run(async () => {
                  await api(`/v1/admin/cases/${id}/messages`, { body: { text } });
                  setText("");
                  thread.reload();
                  onChange();
                })
              }
            >
              Send reply
            </button>
            {t.case.status === "open" && (
              <button
                disabled={busy}
                onClick={() =>
                  run(async () => {
                    await api(`/v1/admin/cases/${id}/close`, { method: "POST" });
                    onClosed();
                  })
                }
              >
                Close case
              </button>
            )}
          </div>
        </>
      )}
    </div>
  );
}
