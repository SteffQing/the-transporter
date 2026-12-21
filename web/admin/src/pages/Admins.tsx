// Who can use this site. Super admins only, and the server checks that too.
import { useState, type FormEvent } from "react";
import { api, type Admin } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, PersonLink, Segmented, Sheet, Status } from "../components/ui";
import { when } from "../format";
import { useApi, useSession } from "../hooks";

type Role = Admin["role"];
const roleText: Record<Role, string> = { admin: "Admin", super_admin: "Super admin" };

const columns: Column<Admin>[] = [
  { key: "who", header: "Name", value: (a) => a.full_name || a.email, cell: (a) => <PersonLink id={a.id} name={a.full_name || a.email} />, phone: "title", sortable: true },
  { key: "email", header: "Email", value: (a) => a.email },
  { key: "seen", header: "Last active", value: (a) => a.seen_at ?? "", cell: (a) => (a.seen_at ? when(a.seen_at) : "Never"), sortable: true, phone: "hide" },
  {
    key: "role",
    header: "Role",
    value: (a) => roleText[a.role],
    cell: (a) => <Status tone={a.role === "super_admin" ? "act" : "plain"}>{roleText[a.role]}</Status>,
    phone: "aside",
  },
];

type Open = { kind: "add" } | { kind: "change" | "remove"; admin: Admin };

export function Admins() {
  const me = useSession()?.user_id;
  const admins = useApi<{ admins: Admin[] }>("/v1/admin/admins");
  const [open, setOpen] = useState<Open | null>(null);
  const [done, setDone] = useState<string | null>(null);
  const start = (o: Open) => (setDone(null), setOpen(o));
  const finish = (msg: string) => {
    setOpen(null);
    setDone(msg);
    admins.reload();
  };

  return (
    <>
      <PageHead title="Admins">
        <button onClick={() => start({ kind: "add" })}>Add an admin</button>
      </PageHead>
      {done && <p className="toast" role="status">{done}</p>}
      <ErrorNote message={admins.error} onRetry={admins.reload} />
      <Table
        label="Admins"
        rows={admins.data?.admins}
        loading={admins.loading}
        columns={columns}
        rowKey={(a) => a.id}
        actions={(a) =>
          a.id === me ? (
            <span className="muted small">This is you</span>
          ) : (
            <>
              <button className="ghost" onClick={() => start({ kind: "change", admin: a })}>Change role</button>
              <button className="ghost danger" onClick={() => start({ kind: "remove", admin: a })}>Remove</button>
            </>
          )
        }
        empty="No admins yet."
      />
      <Sheet
        open={open !== null}
        title={!open || open.kind === "add" ? "Add an admin" : open.kind === "change" ? "Change their role?" : "Remove this admin?"}
        onClose={() => setOpen(null)}
      >
        {open?.kind === "add" && <AddForm onDone={finish} />}
        {open?.kind === "change" && <Confirm key={open.admin.id} admin={open.admin} to={open.admin.role === "admin" ? "super_admin" : "admin"} onDone={finish} />}
        {open?.kind === "remove" && <Confirm key={open.admin.id} admin={open.admin} to={null} onDone={finish} />}
      </Sheet>
    </>
  );
}

function RoleHelp({ role }: { role: Role }) {
  return (
    <p className="muted">
      {role === "admin"
        ? "An admin decides checks, suspends drivers, blocks people and cancels trips. They see only the last 4 digits of account numbers and can't approve withdrawals."
        : "A super admin can do everything, including sending money and adding or removing admins."}
    </p>
  );
}

function AddForm({ onDone }: { onDone: (msg: string) => void }) {
  const [email, setEmail] = useState("");
  const [role, setRole] = useState<Role>("admin");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await api("/v1/admin/admins", { body: { email: email.trim(), role } });
      onDone(`${email.trim()} can now sign in here.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work.");
      setBusy(false);
    }
  }

  return (
    <form className="form" onSubmit={submit}>
      <p>They need to have signed in once, in the app or on this site, with the email you type.</p>
      <label>
        Their email
        <input type="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
      </label>
      <Segmented
        label="Role"
        value={role}
        onChange={setRole}
        options={[
          { value: "admin", label: "Admin" },
          { value: "super_admin", label: "Super admin" },
        ]}
      />
      <RoleHelp role={role} />
      <ErrorNote message={error} />
      <button className="big" disabled={busy || !email.trim()}>Add as {roleText[role].toLowerCase()}</button>
    </form>
  );
}

/** to: the new role, or null to remove them. */
function Confirm({ admin, to, onDone }: { admin: Admin; to: Role | null; onDone: (msg: string) => void }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const name = admin.full_name || admin.email;

  async function go() {
    setBusy(true);
    setError(null);
    try {
      await api(`/v1/admin/admins/${admin.id}`, to ? { method: "PUT", body: { role: to } } : { method: "DELETE" });
      onDone(to ? `${name} is now ${to === "admin" ? "an admin" : "a super admin"}.` : `${name} can't use this site any more.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work.");
      setBusy(false);
    }
  }

  return (
    <div className="form">
      <p>
        {to
          ? `${name} becomes ${to === "admin" ? "an admin" : "a super admin"} and is signed out everywhere, so they have to sign in again.`
          : `${name} loses access to this site now and is signed out everywhere. Their Transporter account stays, as an ordinary one.`}
      </p>
      {to && <RoleHelp role={to} />}
      <ErrorNote message={error} />
      <button className="big" onClick={go} disabled={busy}>{to ? `Make ${to === "admin" ? "an admin" : "a super admin"}` : "Remove"}</button>
    </div>
  );
}
