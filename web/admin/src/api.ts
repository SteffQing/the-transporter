// Everything that talks to the Go API lives here: types, the fetch wrapper,
// session storage and token refresh. Pages never call fetch directly.

export const API_URL = (import.meta.env.VITE_API_URL as string | undefined) ?? "http://localhost:8080";

// ---------- types (mirror docs/api.md; money is kobo) ----------

export type Session = { access_token: string; refresh_token: string; user_id: string; role: string };

export type Overview = {
  money: {
    gross_today_kobo: number; // fares from bookings completed today
    gross_7d_kobo: number;
    gross_30d_kobo: number;
    commission_7d_kobo: number;
    commission_30d_kobo: number;
    collected_today_kobo: number; // booking payments that arrived today
    held_kobo: number; // paid, trip not done yet
    awaiting_kobo: number; // approved, passenger hasn't paid yet
    payouts_due_kobo: number;
    refunds_due_kobo: number;
    withdrawals_waiting: number; // people whose withdrawal needs approving
    transfers_stuck: number;
  };
  people: { riders: number; new_riders_7d: number; verified: number; drivers_approved: number; drivers_pending: number; checks_waiting: number };
  trips: {
    departing_today: number;
    upcoming: number;
    on_the_road: number;
    requests_waiting: number;
    completed_7d: number;
    cancelled_7d: number;
    seats_released_7d: number;
  };
  daily: { day: string; gross_kobo: number; trips: number }[];
  recent: Movement[];
  backup: { last_at: string | null }; // last successful nightly backup
};

/** Money in (a booking payment) or out (a refund or payout). No wallets exist. */
export type Movement = {
  id: string;
  transfer_id: number | null;
  kind: "payment" | "refund" | "payout";
  email: string;
  full_name: string;
  amount_kobo: number;
  status: "paid" | "part_paid" | "closed" | "ready" | "requested" | "queued" | "pending" | "sent" | "failed" | "needs_account";
  error: string | null;
  at: string;
};

/** Everything one person asked to withdraw, waiting for an admin. */
export type Withdrawal = {
  user_id: string;
  full_name: string;
  email: string;
  phone: string | null;
  bank_name: string | null;
  account_name: string | null;
  last4: string | null;
  account_updated_at: string | null; // sent back on approval, so a changed account is caught
  total_kobo: number;
  requested_at: string;
  items: {
    id: number;
    kind: "refund" | "payout";
    amount_kobo: number;
    route: string | null;
    fare_kobo: number | null;
    booking_status: BookingStatus | null;
    reason: string | null;
  }[];
};

export type Person = {
  id: string;
  email: string;
  full_name: string;
  phone: string | null;
  role: "rider" | "driver" | "admin";
  driver_status: "pending" | "approved" | "suspended" | null;
  trips: number;
  verified: boolean;
  bank_on_file: boolean;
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
  id_verified: boolean;
  licence_verified: boolean;
  vehicle_verified: boolean;
  created_at: string;
};

export type TripStatus = "published" | "in_progress" | "completed" | "cancelled";

export type Stop = { seq: number; name: string; area: string; city: string; at: string; distance_from_start_m: number };

export type Trip = {
  id: string;
  driver_id: string;
  status: TripStatus;
  departure_at: string;
  seats_total: number;
  contribution_kobo: number;
  total_distance_m: number;
  notes: string;
  cancel_reason: string | null;
  stops: Stop[];
};

export type AdminTrip = Trip & {
  driver_name: string;
  driver_phone: string | null;
  seats_confirmed: number;
  pending_requests: number;
  paid_kobo: number;
};

export type BookingStatus = "pending" | "approved" | "confirmed" | "declined" | "released" | "expired" | "cancelled" | "completed" | "no_show";

/** A booking on a trip, as support sees it. */
export type TripBooking = {
  id: string;
  passenger_name: string;
  seats: number;
  amount_kobo: number;
  status: BookingStatus;
  boarded_at: string | null;
  no_show_at: string | null;
  no_show_fee_kobo: number; // kept from a no-show's fare; 0 once refunded
  cancel_reason: string | null;
  board: Stop;
  alight: Stop;
};

/** A conversation someone started from Support in the app. */
export type Case = {
  id: number;
  status: "open" | "closed";
  about: string | null; // the route, when it is about a ride
  last_message: string;
  last_from_us: boolean;
  updated_at: string;
  user_id: string;
  full_name: string;
  email: string;
  phone: string | null;
};

export type CaseThread = { case: Case; messages: { id: number; from_us: boolean; body: string; created_at: string }[] };

export type CheckKind = "nin" | "licence" | "vehicle";

export type Check = {
  id: number;
  user_id: string;
  kind: CheckKind;
  status: "submitted" | "approved" | "rejected";
  details: Record<string, string>;
  files: string[];
  submitted_at: string;
  full_name: string;
  email: string;
  phone: string | null;
  nin?: string; // nin checks only
};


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

/** Fetch an uploaded check file with the admin's token and return a local object URL for <img>. */
export async function fileUrl(checkId: number, name: string): Promise<string> {
  const res = await fetch(`${API_URL}/v1/admin/checks/${checkId}/files/${encodeURIComponent(name)}`, {
    headers: { Authorization: `Bearer ${session.get()?.access_token ?? ""}` },
  });
  if (!res.ok) throw new ApiError(res.status, "Couldn't load this file");
  return URL.createObjectURL(await res.blob());
}
