// Finds anyone from any page. It asks the server, so it isn't limited to what a
// table happens to have loaded.
import { useEffect, useRef, useState, type FormEvent } from "react";
import { Link, useLocation } from "wouter";
import { api, type Found } from "../api";

const MIN = 3;

function about(f: Found) {
  const role = f.role === "super_admin" ? "Super admin" : f.role === "admin" ? "Admin" : f.driver_status ? "Driver" : "Passenger";
  return [f.blocked ? "Blocked" : role, f.phone ?? f.email, f.plate_number].filter(Boolean).join(", ");
}

export function SearchBox() {
  const [path, go] = useLocation();
  const [q, setQ] = useState("");
  const [found, setFound] = useState<Found[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [open, setOpen] = useState(false);
  const box = useRef<HTMLFormElement>(null);
  const term = q.trim();

  useEffect(() => {
    setFound(null);
    setError(null);
    if (term.length < MIN) return;
    let alive = true;
    const t = setTimeout(() => {
      api<{ people: Found[] }>("/v1/admin/search", { body: { q: term } })
        .then((r) => alive && setFound(r.people))
        .catch((e: Error) => alive && setError(e.message));
    }, 250);
    return () => {
      alive = false;
      clearTimeout(t);
    };
  }, [term]);

  // Done once a page opens.
  useEffect(() => {
    setQ("");
    setOpen(false);
  }, [path]);

  function submit(e: FormEvent) {
    e.preventDefault();
    if (found?.length) go(`/people/${found[0].id}`);
  }

  return (
    <form
      ref={box}
      className="find"
      role="search"
      onSubmit={submit}
      onFocus={() => setOpen(true)}
      onBlur={(e) => !box.current?.contains(e.relatedTarget) && setOpen(false)}
      onKeyDown={(e) => e.key === "Escape" && setOpen(false)}
    >
      <input
        type="search"
        value={q}
        onChange={(e) => (setQ(e.target.value), setOpen(true))}
        placeholder="Name, phone, email or plate"
        aria-label="Find anyone by name, phone, email or plate number"
        autoComplete="off"
        maxLength={100}
      />
      {open && term !== "" && (
        // Keeps the focus where it is, so a tap on a result isn't lost to the blur.
        <div className="find-results" onMouseDown={(e) => e.preventDefault()}>
          <p className="find-note" role="status">
            {term.length < MIN
              ? "Type at least 3 characters."
              : (error ?? (!found ? "Looking..." : found.length === 0 ? `Nobody matches "${term}".` : found.length === 20 ? "The first 20. Type more to narrow it down." : ""))}
          </p>
          {found && found.length > 0 && (
            <ul>
              {found.map((f) => (
                <li key={f.id}>
                  <Link href={`/people/${f.id}`}>
                    <strong>{f.full_name || f.email}</strong>
                    <span>{about(f)}</span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </form>
  );
}
