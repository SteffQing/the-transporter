// Alerts in this browser when a check or a withdrawal starts waiting. Firebase
// is only downloaded when someone turns them on, never with the page.
import { api, session } from "./api";

const env = import.meta.env as Record<string, string | undefined>;
const config = {
  apiKey: env.VITE_FIREBASE_API_KEY,
  authDomain: env.VITE_FIREBASE_AUTH_DOMAIN,
  projectId: env.VITE_FIREBASE_PROJECT_ID,
  storageBucket: env.VITE_FIREBASE_STORAGE_BUCKET,
  messagingSenderId: env.VITE_FIREBASE_MESSAGING_SENDER_ID,
  appId: env.VITE_FIREBASE_APP_ID,
};
const vapidKey = env.VITE_FIREBASE_VAPID_PUBLIC_KEY;

/** False when this build has no Firebase settings: the switch is hidden. */
export const pushConfigured = Boolean(config.apiKey && config.projectId && config.messagingSenderId && config.appId && vapidKey);

type Saved = { token: string; user_id: string; at: number };
const KEY = "transporter.admin.push";
const WEEK = 7 * 24 * 60 * 60 * 1000;

function saved(): Saved | null {
  try {
    return JSON.parse(localStorage.getItem(KEY) ?? "null");
  } catch {
    return null;
  }
}

function save(s: Saved | null) {
  try {
    if (s) localStorage.setItem(KEY, JSON.stringify(s));
    else localStorage.removeItem(KEY);
  } catch {
    /* private mode */
  }
}

export type PushState = "on" | "off" | "blocked" | "unsupported";

export function pushState(): PushState {
  if (!("Notification" in window) || !("serviceWorker" in navigator) || !("PushManager" in window)) return "unsupported";
  if (Notification.permission === "denied") return "blocked";
  const s = saved();
  return Notification.permission === "granted" && s && s.user_id === session.get()?.user_id ? "on" : "off";
}

async function messaging() {
  const [{ getApps, initializeApp }, m] = await Promise.all([import("firebase/app"), import("firebase/messaging")]);
  return { m, instance: m.getMessaging(getApps()[0] ?? initializeApp(config)) };
}

async function register() {
  const user = session.get()?.user_id;
  if (!user) return;
  await navigator.serviceWorker.register("/sw.js");
  const serviceWorkerRegistration = await navigator.serviceWorker.ready;
  const { m, instance } = await messaging();
  const token = await m.getToken(instance, { vapidKey, serviceWorkerRegistration });
  await api("/v1/me/devices", { body: { token, platform: "web" } });
  save({ token, user_id: user, at: Date.now() });
}

export async function turnOnPush() {
  // Asked first: browsers only allow the question straight after a tap.
  if ((await Notification.requestPermission()) !== "granted") return;
  await register();
}

/** Also runs at sign-out, so a shared computer stops getting alerts. */
export async function turnOffPush() {
  const s = saved();
  if (!s) return;
  await api(`/v1/me/devices/${encodeURIComponent(s.token)}`, { method: "DELETE" });
  save(null);
  const { m, instance } = await messaging();
  await m.deleteToken(instance);
}

/** Firebase forgets browsers it hasn't heard from, so say hello once a week. */
export function keepPushAlive() {
  if (pushConfigured && pushState() === "on" && Date.now() - (saved()?.at ?? 0) > WEEK) register().catch(() => {});
}
