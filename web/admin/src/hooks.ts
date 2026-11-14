import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from "react";
import { api, session, type Session } from "./api";

/** GET a path; re-fetch with reload(). */
export function useApi<T>(path: string) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const reload = useCallback(() => {
    setLoading(true);
    api<T>(path)
      .then((d) => {
        setData(d);
        setError(null);
      })
      .catch((e: Error) => setError(e.message))
      .finally(() => setLoading(false));
  }, [path]);

  useEffect(reload, [reload]);
  return { data, error, loading, reload };
}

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
