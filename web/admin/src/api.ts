// Everything that talks to the Go API lives here: types, the fetch wrapper,
// session storage and token refresh. Pages never call fetch directly.

export const API_URL = (import.meta.env.VITE_API_URL as string | undefined) ?? "http://localhost:8080";

// ---------- types (mirror docs/api.md; money is kobo) ----------

export type Session = { access_token: string; refresh_token: string; user_id: string; role: string };

export type Overview = {
  money: {
    gross_today_kobo: number;
    gross_7d_kobo: number;
    gross_30d_kobo: number;
    commission_7d_kobo: number;
    commission_30d_kobo: number;
    cash_share_7d_pct: number;
    wallet_float_kobo: number;
    driver_owed_kobo: number;
    topups_today_kobo: number;
  };
  people: { riders: number; new_riders_7d: number; drivers_approved: number; drivers_pending: number; drivers_online: number };
  trips: { today: number; open_now: number; completed_7d: number; cancelled_7d: number; no_drivers_7d: number };
  daily: { day: string; gross_kobo: number; trips: number }[];
  ledger: LedgerEntry[];
};

export type LedgerEntry = {
  id: number;
  email: string;
  kind: "topup" | "ride_charge" | "driver_earning" | "payout" | "refund";
  amount_kobo: number;
  reference: string;
  created_at: string;
};

export type Person = {
  id: string;
  email: string;
  full_name: string;
  phone: string | null;
  role: "rider" | "driver" | "admin";
  driver_status: "pending" | "approved" | "suspended" | null;
  trips: number;
  balance_kobo: number;
  created_at: string;
};

export type Driver = {
  user_id: string;
  full_name: string;
  phone: string | null;
  status: "pending" | "approved" | "suspended";
  vehicle_make: string;
  vehicle_model: string;
  vehicle_color: string;
  plate_number: string;
  seats: number;
  created_at: string;
};

export type TripStatus = "requested" | "matched" | "driver_arrived" | "in_progress" | "completed" | "cancelled";

export type Trip = {
  id: string;
  rider_id: string;
  driver_id: string | null;
  pickup_point_id: number;
  dropoff_point_id: number;
  seats: number;
  status: TripStatus;
  fare_kobo: number;
  payment_method: "wallet" | "cash";
  cancel_reason: string | null;
  requested_at: string;
};

export type Point = { id: number; name: string; area: string; city: string; lat: number; lng: number; active: boolean };

// ---------- session ----------

const KEY = "transporter.admin.session";

export const session = {
  get(): Session | null {
    try {
      return JSON.parse(localStorage.getItem(KEY) ?? "null");
    } catch {
      return null;
    }
  },
  set(s: Session | null) {
    try {
      if (s) localStorage.setItem(KEY, JSON.stringify(s));
      else localStorage.removeItem(KEY);
    } catch {
      /* private mode: session lasts for this tab only */
    }
    window.dispatchEvent(new Event("session"));
  },
};

// ---------- fetch wrapper ----------

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

let refreshing: Promise<boolean> | null = null;

async function refresh(): Promise<boolean> {
  const s = session.get();
  if (!s) return false;
  const res = await fetch(`${API_URL}/v1/auth/refresh`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refresh_token: s.refresh_token }),
  });
  if (!res.ok) {
    session.set(null);
    return false;
  }
  session.set(await res.json());
  return true;
}

/** JSON request with the access token; refreshes once on 401. `raw` sends a string body untouched. */
export async function api<T>(path: string, init: { method?: string; body?: unknown; raw?: string } = {}, retried = false): Promise<T> {
  const token = session.get()?.access_token;
  const res = await fetch(`${API_URL}${path}`, {
    method: init.method ?? (init.body !== undefined || init.raw !== undefined ? "POST" : "GET"),
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: init.raw ?? (init.body !== undefined ? JSON.stringify(init.body) : undefined),
  });

  if (res.status === 401 && !retried && !path.startsWith("/v1/auth/")) {
    refreshing ??= refresh().finally(() => (refreshing = null));
    if (await refreshing) return api<T>(path, init, true);
  }
  if (!res.ok) {
    const body = await res.json().catch(() => null);
    throw new ApiError(res.status, body?.error?.message ?? `Request failed (${res.status})`);
  }
  return res.status === 204 ? (undefined as T) : res.json();
}
