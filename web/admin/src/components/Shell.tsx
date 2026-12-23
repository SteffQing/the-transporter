// App frame. Phones: a slim top bar (brand + account) and tabs along the
// bottom, within thumb reach. Wider screens: one left rail with all of it.
// Search is at the top of every page on both.
import type { ReactNode } from "react";
import { Link, useLocation } from "wouter";
import { useIsSuper } from "../hooks";
import { SearchBox } from "./SearchBox";

const tabs = [
  { href: "/", label: "Overview" },
  { href: "/checks", label: "Checks" },
  { href: "/withdrawals", label: "Withdrawals" },
  { href: "/people", label: "People" },
  { href: "/trips", label: "Trips" },
];

export function Shell({ children }: { children: ReactNode }) {
  const [path] = useLocation();
  const isSuper = useIsSuper();
  const current = (href: string) => (path === href || (href === "/people" && path.startsWith("/people/")) ? "page" : undefined);

  return (
    <div className="shell">
      <header className="topbar">
        <Brand />
        <Link href="/account" className="topbar-link" aria-current={current("/account")}>
          Account
        </Link>
      </header>

      <nav className="nav" aria-label="Main">
        <Brand />
        {tabs.map((t) => (
          <Link key={t.href} href={t.href} className="nav-link" aria-current={current(t.href)}>
            {t.label}
          </Link>
        ))}
        {/* Five tabs is all a phone has room for: there, these are under Account. */}
        <Link href="/rules" className="nav-link nav-wide" aria-current={current("/rules")}>
          Rules
        </Link>
        <Link href="/routes" className="nav-link nav-wide" aria-current={current("/routes")}>
          Routes
        </Link>
        {isSuper && (
          <>
            <Link href="/activity" className="nav-link nav-wide" aria-current={current("/activity")}>
              Activity
            </Link>
            <Link href="/admins" className="nav-link nav-wide" aria-current={current("/admins")}>
              Admins
            </Link>
          </>
        )}
        <Link href="/account" className="nav-link nav-wide nav-last" aria-current={current("/account")}>
          Account
        </Link>
      </nav>

      <main className="main">
        <SearchBox />
        {children}
      </main>
    </div>
  );
}

function Brand() {
  return <span className="brand">Transporter admin</span>;
}
