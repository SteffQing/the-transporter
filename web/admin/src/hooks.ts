import { useCallback, useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
import { api, session, type Session } from "./api";

/** GET a path; re-fetch with reload(). */
export function useApi<T>(path: string) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const latest = useRef(path);
  latest.current = path;

  const reload = useCallback(() => {
    const current = () => latest.current === path;
    setLoading(true);
    api<T>(path)
      .then((d) => {
        if (!current()) return;
        setData(d);
        setError(null);
      })
      .catch((e: Error) => current() && setError(e.message))
      .finally(() => current() && setLoading(false));
  }, [path]);

  useEffect(() => {
    setData(null); // another path is another thing: never show the last one under it
    reload();
  }, [reload]);
  return { data, error, loading, reload };
}

/** A long list from the server, a page at a time. Give it to a Table as `list`. */
export type List<T> = {
  rows: T[] | null; // null until the first page is here
  loading: boolean;
  error: string | null;
  /** What the person is searching for. The server does the searching. */
  q: string;
  setQ: (q: string) => void;
  more: boolean;
  loadMore: () => void;
  /** Starts again from the first page. */
  reload: () => void;
};

/** GET pages of `field` from a path; a search is a POST, so names stay out of URLs. */
export function useList<T>(path: string, field: string, rowKey: (row: T) => string, filter = ""): List<T> {
  const [q, setQ] = useState("");
  const [term, setTerm] = useState("");
  const [rows, setRows] = useState<T[] | null>(null);
  const [next, setNext] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const turn = useRef(0); // only the latest question may answer
  const key = useRef(rowKey);
  key.current = rowKey;

  useEffect(() => {
    const t = setTimeout(() => setTerm(q.trim()), 250);
    return () => clearTimeout(t);
  }, [q]);

  const load = useCallback(
    (after: string | null) => {
      const mine = ++turn.current;
      const params = { ...Object.fromEntries(new URLSearchParams(filter)), ...(after && { after }) };
      setLoading(true);
      setError(null);
      api<{ next?: string | null } & Record<string, T[]>>(term ? path : `${path}?${new URLSearchParams(params)}`, term ? { body: { q: term, ...params } } : {})
        .then((page) => {
          if (mine !== turn.current) return;
          setNext(page.next ?? null);
          setRows((old) => {
            if (!after || !old) return page[field];
            // A row that moved since the last page can come twice.
            const have = new Set(old.map(key.current));
            return [...old, ...page[field].filter((r) => !have.has(key.current(r)))];
          });
        })
        .catch((e: Error) => mine === turn.current && setError(e.message))
        .finally(() => mine === turn.current && setLoading(false));
    },
    [path, field, filter, term],
  );
  const reload = useCallback(() => load(null), [load]);

  useEffect(() => setRows(null), [path, filter]); // another list: never show the last one under it
  useEffect(reload, [reload]);
  return { rows, loading, error, q, setQ, more: next !== null, loadMore: () => load(next), reload };
}

/** Super admins also handle money and other admins. This only decides what to show: the server decides what is allowed. */
export const useIsSuper = () => useSession()?.admin_role === "super_admin";

/** Current session; re-renders on sign-in/out (in this tab or another). */
export function useSession(): Session | null {
  const raw = useSyncExternalStore(
    (cb) => {
      window.addEventListener("session", cb);
      window.addEventListener("storage", cb);
      return () => {
        window.removeEventListener("session", cb);
        window.removeEventListener("storage", cb);
      };
    },
    () => JSON.stringify(session.get()),
  );
  return useMemo(() => JSON.parse(raw) as Session | null, [raw]);
}

export function useMediaQuery(query: string) {
  return useSyncExternalStore(
    (cb) => {
      const m = window.matchMedia(query);
      m.addEventListener("change", cb);
      return () => m.removeEventListener("change", cb);
    },
    () => window.matchMedia(query).matches,
  );
}
