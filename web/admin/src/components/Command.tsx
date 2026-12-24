// Find anyone, or go anywhere, from any page: Ctrl K (Cmd K on a Mac) or "/".
// People come from the server, so it isn't limited to what a table has loaded.
import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from "react";
import { useLocation } from "wouter";
import { api, type Found } from "../api";
import { Icon, type IconName } from "./Icon";

const MIN = 3;

export type Place = { href: string; label: string; icon: IconName; keys?: string };

function about(f: Found) {
  const role = f.role === "super_admin" ? "Super admin" : f.role === "admin" ? "Admin" : f.driver_status ? "Driver" : "Passenger";
  return [f.blocked ? "Blocked" : role, f.phone ?? f.email, f.plate_number].filter(Boolean).join(", ");
}

type Item = { key: string; href: string; title: string; detail?: string; icon: IconName; keys?: string };

export function Command({ open, onClose, places }: { open: boolean; onClose: () => void; places: Place[] }) {
  const ref = useRef<HTMLDialogElement>(null);
  const input = useRef<HTMLInputElement>(null);
  const [, go] = useLocation();
  const [q, setQ] = useState("");
  const [found, setFound] = useState<Found[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [active, setActive] = useState(0);
  const term = q.trim();

  useEffect(() => {
    const d = ref.current;
    if (!d) return;
    if (open && !d.open) {
      setQ("");
      d.showModal();
      input.current?.focus();
    }
    if (!open && d.open) d.close();
  }, [open]);

  useEffect(() => {
    setFound(null);
    setError(null);
    if (term.length < MIN) return;
    let alive = true;
    const t = setTimeout(() => {
      api<{ people: Found[] }>("/v1/admin/search", { body: { q: term } })
        .then((r) => alive && setFound(r.people))
        .catch((e: Error) => alive && setError(e.message));
    }, 200);
    return () => {
      alive = false;
      clearTimeout(t);
    };
  }, [term]);

  const items = useMemo<Item[]>(() => {
    const lower = term.toLowerCase();
    const pages = places
      .filter((p) => !lower || p.label.toLowerCase().includes(lower))
      .map((p) => ({ key: p.href, href: p.href, title: p.label, icon: p.icon, keys: p.keys }));
    const people = (found ?? []).map((f) => ({
      key: f.id,
      href: `/people/${f.id}`,
      title: f.full_name || f.email,
      detail: about(f),
      icon: "account" as IconName,
    }));
    return [...people, ...pages];
  }, [term, found, places]);

  useEffect(() => setActive(0), [items.length, term]);

  function pick(it: Item | undefined) {
    if (!it) return;
    onClose();
    go(it.href);
  }

  function keys(e: KeyboardEvent) {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setActive((a) => Math.min(a + 1, items.length - 1));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setActive((a) => Math.max(a - 1, 0));
    } else if (e.key === "Enter") {
      e.preventDefault();
      pick(items[active]);
    }
  }

  const note =
    term.length > 0 && term.length < MIN
      ? "Type at least 3 characters to find a person."
      : term.length >= MIN
        ? (error ?? (!found ? "Looking..." : found.length === 0 ? `Nobody matches "${term}".` : found.length === 20 ? "The first 20 people. Type more to narrow it down." : null))
        : null;
  const peopleCount = found?.length ?? 0;

  return (
    <dialog ref={ref} className="cmd" onClose={onClose} onClick={(e) => e.target === ref.current && onClose()} aria-label="Find a person or go to a page">
      <div className="cmd-field">
        <Icon name="search" />
        <input
          ref={input}
          value={q}
          onChange={(e) => setQ(e.target.value)}
          onKeyDown={keys}
          placeholder="Find a person by name, phone, email or plate, or go to a page"
          aria-label="Find a person or go to a page"
          aria-controls="cmd-list"
          aria-activedescendant={items[active] ? `cmd-${items[active].key}` : undefined}
          autoComplete="off"
          maxLength={100}
          role="combobox"
          aria-expanded="true"
        />
        <kbd className="kbd">Esc</kbd>
      </div>
      {note && <p className="cmd-note" role="status">{note}</p>}
      <ul className="cmd-list" id="cmd-list" role="listbox" aria-label="Results">
        {items.map((it, i) => (
          <li key={it.key} role="presentation">
            {(i === 0 && peopleCount > 0) && <p className="cmd-group">People</p>}
            {i === peopleCount && <p className="cmd-group">Pages</p>}
            <a
              id={`cmd-${it.key}`}
              role="option"
              aria-selected={i === active}
              href={it.href}
              className="cmd-item"
              onMouseMove={() => setActive(i)}
              onClick={(e) => {
                e.preventDefault();
                pick(it);
              }}
            >
              <Icon name={it.icon} />
              <span className="cmd-text">
                <span>{it.title}</span>
                {it.detail && <span className="cmd-detail">{it.detail}</span>}
              </span>
              {it.keys && <kbd className="kbd">{it.keys}</kbd>}
              {i === active && <Icon name="enter" className="cmd-enter" />}
            </a>
          </li>
        ))}
      </ul>
    </dialog>
  );
}
