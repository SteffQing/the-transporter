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

/** Super admins also handle money and other admins. This only decides what to show: the server decides what is allowed. */
export const useIsSuper = () => useSession()?.role === "super_admin";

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
