// App frame. Wide screens: a quiet sidebar with every page, counts for what is
// waiting, and you at the bottom. Phones: a slim bar with the menu, the page's
// name and search; the same sidebar slides in from the left.
// Ctrl K (Cmd K) or "/" opens search anywhere; "g" then a letter goes to a page.
import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { Link, useLocation } from "wouter";
import type { Overview } from "../api";
import { useApi, useIsSuper } from "../hooks";
import { setTheme, useTheme, type Theme } from "../theme";
import { Command, type Place } from "./Command";
import { Icon, type IconName } from "./Icon";

type NavItem = Place & { count?: number };

const main: Place[] = [
  { href: "/", label: "Overview", icon: "overview", keys: "G O" },
  { href: "/checks", label: "Checks", icon: "checks", keys: "G C" },
  { href: "/withdrawals", label: "Withdrawals", icon: "withdrawals", keys: "G W" },
  { href: "/people", label: "People", icon: "people", keys: "G P" },
  { href: "/trips", label: "Trips", icon: "trips", keys: "G T" },
  { href: "/routes", label: "Routes", icon: "routes", keys: "G R" },
];
const settings: Place[] = [{ href: "/rules", label: "Rules", icon: "rules" }];
const superOnly: Place[] = [
  { href: "/activity", label: "Activity", icon: "activity" },
  { href: "/admins", label: "Admins", icon: "admins" },
];
const account: Place = { href: "/account", label: "Account", icon: "account" };

const isMac = typeof navigator !== "undefined" && /Mac|iPhone|iPad/.test(navigator.platform);

export function Shell({ children }: { children: ReactNode }) {
  const [path, go] = useLocation();
  const isSuper = useIsSuper();
  const [drawer, setDrawer] = useState(false);
  const [cmd, setCmd] = useState(false);
  const counts = useApi<Overview>("/v1/admin/overview");
  const me = useApi<{ email: string; full_name: string }>("/v1/me");

  // Counts follow what you just did on another page.
  const { reload } = counts;
  const first = useRef(true);
  useEffect(() => {
    if (first.current) {
      first.current = false;
      return;
    }
    reload();
  }, [path, reload]);
  useEffect(() => setDrawer(false), [path]);

  const groups = useMemo(() => {
    const c = counts.data;
    const withCount = (p: Place): NavItem => ({
      ...p,
      count: p.href === "/checks" ? c?.people.checks_waiting : p.href === "/withdrawals" && isSuper ? c?.money.withdrawals_waiting : undefined,
    });
    return [main.map(withCount), [...settings, ...(isSuper ? superOnly : [])]];
  }, [counts.data, isSuper]);
  const places = useMemo(() => [...groups.flat(), account], [groups]);

  // Keyboard: search, and "g" then a letter.
  useEffect(() => {
    let pending = false;
    let timer = 0;
    function onKey(e: KeyboardEvent) {
      const t = e.target as HTMLElement | null;
      const typing = !!t && (t.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName));
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k") {
        e.preventDefault();
        setCmd((o) => !o);
        return;
      }
      if (typing || e.metaKey || e.ctrlKey || e.altKey || document.querySelector("dialog[open]")) return;
      if (e.key === "/") {
        e.preventDefault();
        setCmd(true);
      } else if (pending) {
        pending = false;
        const hit = main.find((p) => p.keys?.endsWith(e.key.toUpperCase()));
        if (hit) go(hit.href);
      } else if (e.key === "g") {
        pending = true;
        clearTimeout(timer);
        timer = window.setTimeout(() => (pending = false), 1200);
      }
    }
    window.addEventListener("keydown", onKey);
    return () => {
      window.removeEventListener("keydown", onKey);
      clearTimeout(timer);
    };
  }, [go]);

  const current = (href: string) =>
    path === href || (href !== "/" && path.startsWith(href + "/")) ? ("page" as const) : undefined;
  const here = places.find((p) => current(p.href)) ?? (path.startsWith("/people/") ? main[3] : undefined);
  const name = me.data ? me.data.full_name || me.data.email : "";

  return (
    <div className="shell" data-drawer={drawer || undefined}>
      <header className="topbar">
        <button className="icon-button" onClick={() => setDrawer(true)} aria-label="Open the menu" aria-expanded={drawer}>
          <Icon name="menu" size={18} />
        </button>
        <span className="topbar-title">{here?.label ?? "Transporter"}</span>
        <button className="icon-button" onClick={() => setCmd(true)} aria-label="Search">
          <Icon name="search" size={18} />
        </button>
      </header>

      <div className="scrim" onClick={() => setDrawer(false)} aria-hidden />

      <nav className="side" aria-label="Main">
        <div className="side-head">
          <Link href="/" className="side-brand">
            <span className="side-mark" aria-hidden>T</span>
            Transporter
          </Link>
          <button className="icon-button side-close" onClick={() => setDrawer(false)} aria-label="Close the menu">
            <Icon name="close" />
          </button>
        </div>

        <button className="side-search" onClick={() => setCmd(true)}>
          <Icon name="search" />
          <span>Search</span>
          <kbd className="kbd">{isMac ? "⌘K" : "Ctrl K"}</kbd>
        </button>

        {groups.map((g, i) => (
          <ul key={i} className="side-group">
            {g.map((p) => (
              <li key={p.href}>
                <SideLink item={p} current={current(p.href) ?? (p.href === "/people" && path.startsWith("/people/") ? "page" : undefined)} />
              </li>
            ))}
          </ul>
        ))}

        <div className="side-foot">
          <Link href="/account" className="side-me" aria-current={current("/account")}>
            <span className="avatar" aria-hidden>{(name || "?").slice(0, 1).toUpperCase()}</span>
            <span className="side-me-text">
              <span>{name || "Account"}</span>
              <span className="side-me-role">{isSuper ? "Super admin" : "Admin"}</span>
            </span>
          </Link>
          <ThemeSwitch />
        </div>
      </nav>

      <main className="main" id="main">
        {children}
      </main>

      <Command open={cmd} onClose={() => setCmd(false)} places={places} />
    </div>
  );
}

function SideLink({ item, current }: { item: NavItem; current?: "page" }) {
  return (
    <Link href={item.href} className="side-link" aria-current={current}>
      <Icon name={item.icon as IconName} />
      <span>{item.label}</span>
      {!!item.count && (
        <span className="side-count" aria-label={`${item.count} waiting`}>
          {item.count}
        </span>
      )}
    </Link>
  );
}

const themes: { value: Theme; icon: IconName; label: string }[] = [
  { value: "light", icon: "sun", label: "Light" },
  { value: "dark", icon: "moon", label: "Dark" },
  { value: "system", icon: "system", label: "Same as this device" },
];

function ThemeSwitch() {
  const theme = useTheme();
  return (
    <div className="theme-switch" role="radiogroup" aria-label="Colours">
      {themes.map((t) => (
        <button key={t.value} role="radio" aria-checked={theme === t.value} aria-label={t.label} title={t.label} onClick={() => setTheme(t.value)}>
          <Icon name={t.icon} size={14} />
        </button>
      ))}
    </div>
  );
}
