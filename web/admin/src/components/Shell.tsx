// App frame. Phones: a slim top bar (brand + account) and tabs along the
// bottom, within thumb reach. Wider screens: one left rail with all of it.
import { useState, type ReactNode } from "react";
import { Link, useLocation } from "wouter";
import { addPasskey, signOut } from "../auth";

const tabs = [
  { href: "/", label: "Overview" },
  { href: "/checks", label: "Checks" },
  { href: "/withdrawals", label: "Withdrawals" },
  { href: "/support", label: "Support" },
  { href: "/people", label: "People" },
  { href: "/trips", label: "Trips" },
];

export function Shell({ children }: { children: ReactNode }) {
  const [path] = useLocation();
  const [note, setNote] = useState<string | null>(null);

  async function onAddPasskey() {
    try {
      await addPasskey();
      setNote("Passkey added. Use it next time you sign in.");
    } catch (e) {
      // NotAllowedError = the person closed the browser prompt; nothing to say.
      setNote(e instanceof Error && e.name !== "NotAllowedError" ? e.message : null);
    }
  }

  const account = (
    <>
      <button className="ghost" onClick={onAddPasskey}>Add passkey</button>
      <button className="ghost" onClick={signOut}>Sign out</button>
    </>
  );

  return (
    <div className="shell">
      <header className="topbar">
        <Brand />
        <details className="account">
          <summary>Account</summary>
          <div className="account-menu">{account}</div>
        </details>
      </header>

      <nav className="nav" aria-label="Main">
        <Brand />
        {tabs.map((t) => (
          <Link key={t.href} href={t.href} className="nav-link" aria-current={path === t.href ? "page" : undefined}>
            {t.label}
          </Link>
        ))}
        <div className="nav-foot">{account}</div>
      </nav>

      <main className="main">
        {note && (
          <p className="toast" role="status">
            {note}
            <button className="ghost" onClick={() => setNote(null)}>Dismiss</button>
          </p>
        )}
        {children}
      </main>
    </div>
  );
}

function Brand() {
  return (
    <span className="brand">Transporter admin</span>
  );
}
