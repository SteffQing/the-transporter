// Light, dark, or whatever the device uses. Only a convenience for this
// browser, so it lives in localStorage and the page works without it.
import { useSyncExternalStore } from "react";

export type Theme = "system" | "light" | "dark";
const KEY = "transporter-admin-theme";

function read(): Theme {
  try {
    const v = localStorage.getItem(KEY);
    return v === "light" || v === "dark" ? v : "system";
  } catch {
    return "system";
  }
}

function apply(t: Theme) {
  const root = document.documentElement;
  if (t === "system") root.removeAttribute("data-theme");
  else root.setAttribute("data-theme", t);
}

export function initTheme() {
  apply(read());
}

export function setTheme(t: Theme) {
  try {
    if (t === "system") localStorage.removeItem(KEY);
    else localStorage.setItem(KEY, t);
  } catch {
    // Private window or blocked storage: it still changes for this visit.
  }
  apply(t);
  window.dispatchEvent(new Event("theme"));
}

export function useTheme(): Theme {
  return useSyncExternalStore(
    (cb) => {
      window.addEventListener("theme", cb);
      return () => window.removeEventListener("theme", cb);
    },
    read,
  );
}
