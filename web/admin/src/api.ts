// Everything that talks to the Go API lives here: types, the fetch wrapper,
// session storage and token refresh. Pages never call fetch directly.

export const API_URL = (import.meta.env.VITE_API_URL as string | undefined) ?? "http://localhost:8080";

// ---------- types (mirror docs/api.md; money is kobo) ----------

export type Session = { access_token: string; refresh_token: string; user_id: string; role: string; admin_role?: string | null };

/**
 * Both admin titles can use this site. What each may do is decided by the server.
 * The title is separate from `role`, which is only ever rider or driver.
 */
export const isAdmin = (title: string | null | undefined) => title === "admin" || title === "super_admin";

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
    transfers_unclear: number; // no final answer from the bank for a day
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
  user_id: string;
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
  account_number: string | null; // in full, super admins only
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
    planned_min: number | null; // a payout's trip: the drive as planned, and as it went
    took_min: number | null;
    too_fast: boolean; // done in under half the planned time
    sent_back: boolean; // an admin sent it back before
  }[];
  hold: "admin" | "restricted" | ""; // why automatic approval leaves them to a person
};

/** Who approves withdrawals: a super admin, or the server (auto). */
export type Approval = { auto: boolean; changed_by: string; changed_at: string | null };

export type Person = {
  id: string;
  email: string;
  full_name: string;
  phone: string | null;
  role: "rider" | "driver" | "admin" | "super_admin";
  driver_status: "pending" | "approved" | "suspended" | null;
  trips: number;
  verified: boolean;
  bank_on_file: boolean;
  blocked: boolean;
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
  passenger_id: string;
  passenger_name: string;
  seats: number;
  amount_kobo: number;
  status: BookingStatus;
  boarded_at: string | null;
  no_show_at: string | null;
  no_show_fee_kobo: number; // kept from a no-show's fare; 0 once refunded
  cancel_reason: string | null;
  admin_refund_kobo?: number | null; // back to them if we cancel now; null when it can't be cancelled
  board: Stop;
  alight: Stop;
};

export type CheckKind = "nin" | "licence" | "vehicle";

export type Check = {
  id: number;
  user_id: string;
  kind: CheckKind;
  status: "submitted" | "approved" | "rejected" | "withdrawn";
  details: Record<string, string>;
  files: string[];
  submitted_at: string;
  full_name: string;
  email: string;
  phone: string | null;
  nin?: string; // nin checks only
};

/** A search result. */
export type Found = {
  id: string;
  full_name: string;
  email: string;
  phone: string | null;
  role: Person["role"];
  driver_status: Person["driver_status"];
  plate_number: string;
  blocked: boolean;
};

/** Everything on one person's page. A closed account has deleted_at and empty lists. */
export type PersonDetail = {
  id: string;
  deleted_at: string | null;
  created_at: string;
  email: string;
  full_name: string;
  phone: string | null;
  photo: string | null;
  role: Person["role"];
  id_verified_at: string | null;
  blocked: boolean;
  driver: {
    status: Driver["status"];
    vehicle_make: string;
    vehicle_model: string;
    vehicle_color: string;
    vehicle_type: string;
    plate_number: string;
    seats: number;
    licence_verified_at: string | null;
    vehicle_verified_at: string | null;
    created_at: string;
  } | null;
  bank: { bank_name: string; account_name: string; last4: string; account_number: string | null; updated_at: string } | null;
  rating: number | null;
  rating_count: number;
  paid_in_kobo: number;
  sent_kobo: number;
  owed_kobo: number;
  restrictions: { kind: "block" | "suspension"; reason: string; by: string | null; created_at: string; lifted_at: string | null; lifted_by: string | null }[];
  checks: { id: number; kind: CheckKind; status: Check["status"]; note: string; submitted_at: string; reviewed_at: string | null; reviewed_by: string | null }[];
  trips: PersonTrip[];
  bookings: PersonBooking[];
  money: Movement[];
  activity?: Activity[]; // what admins did that concerns them
  ratings: { id: number; stars: number; comment: string; as: "driver" | "passenger"; from_id: string; from_name: string; created_at: string }[];
};

export type PersonTrip = {
  id: string;
  route: string;
  departure_at: string;
  status: TripStatus;
  seats_confirmed: number;
  seats_total: number;
  paid_kobo: number;
  cancel_reason: string | null;
};

export type PersonBooking = {
  id: string;
  trip_id: string;
  route: string;
  board_at: string;
  status: BookingStatus;
  seats: number;
  amount_kobo: number;
  driver_id: string;
  driver_name: string;
  cancel_reason: string | null;
  admin_refund_kobo?: number | null; // as in TripBooking
};

/** One line of the activity log. Actions are listed in backend/internal/activity. */
export type Activity = {
  id: number;
  at: string;
  admin_id: string;
  admin_name: string;
  action: string;
  person_id: string | null;
  person_name: string | null;
  trip_id: string | null;
  booking_id: string | null;
  route: string | null;
  amount_kobo: number | null;
  detail: string; // the kind of check, the role or the dates
  reason: string;
};

export type LowRated = {
  user_id: string;
  full_name: string;
  phone: string | null;
  plate_number: string;
  status: Driver["status"];
  blocked: boolean;
  rating: number;
  ratings: number;
};

export type Admin = { id: string; email: string; full_name: string; role: "admin" | "super_admin"; seen_at: string | null };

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

async function failure(res: Response) {
  const body = await res.json().catch(() => null);
  // The site goes live by itself, the server when someone restarts it.
  const missing = res.status === 404 || res.status === 405;
  return new ApiError(res.status, body?.error?.message ?? (missing ? "The server is older than this page. Restart it with the latest version to use this." : `Request failed (${res.status})`));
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
  if (!res.ok) throw await failure(res);
  return res.status === 204 ? (undefined as T) : res.json();
}

/** Fetch an uploaded check file with the admin's token and return a local object URL for <img>. */
export const fileUrl = (checkId: number, name: string) => blobUrl(`/v1/admin/checks/${checkId}/files/${encodeURIComponent(name)}`);

export const photoUrl = (photo: string) => blobUrl(`/v1/photos/${encodeURIComponent(photo)}`);

/** Saves a file from the API. A plain link can't send the token, so it is fetched first. */
export async function download(path: string, name: string) {
  const url = await blobUrl(path);
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60_000); // Safari still reads it after the click
}

/** An <img> can't send the token, so the file is fetched and shown from memory. Revoke the URL when done. */
async function blobUrl(path: string, retried = false): Promise<string> {
  const res = await fetch(`${API_URL}${path}`, {
    headers: { Authorization: `Bearer ${session.get()?.access_token ?? ""}` },
  });
  if (res.status === 401 && !retried) {
    refreshing ??= refresh().finally(() => (refreshing = null));
    if (await refreshing) return blobUrl(path, true);
  }
  if (!res.ok) throw await failure(res);
  return URL.createObjectURL(await res.blob());
}
