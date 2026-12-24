// Sign-in: passkey first, email code as the fallback. Only admins get in.
import { startAuthentication, startRegistration } from "@simplewebauthn/browser";
import { turnOffPush } from "./push";
import { api, ApiError, isAdmin, session, type Session } from "./api";

function accept(s: Session) {
  if (!isAdmin(s.admin_role)) throw new ApiError(403, "This account isn't an admin.");
  session.set(s);
}

export async function signInWithPasskey() {
  const begin = await api<{ ceremony_id: string; options: any }>("/v1/auth/passkeys/login/begin", { method: "POST" });
  const credential = await startAuthentication({ optionsJSON: begin.options });
  accept(
    await api<Session>(`/v1/auth/passkeys/login/finish?ceremony_id=${encodeURIComponent(begin.ceremony_id)}`, {
      raw: JSON.stringify(credential),
    }),
  );
}

export async function requestCode(email: string) {
  await api("/v1/auth/otp/request", { body: { email } });
}

export async function verifyCode(email: string, code: string) {
  accept(await api<Session>("/v1/auth/otp/verify", { body: { email, code } }));
}

export async function addPasskey() {
  const begin = await api<{ options: any }>("/v1/auth/passkeys/register/begin", { method: "POST" });
  const credential = await startRegistration({ optionsJSON: begin.options });
  await api(`/v1/auth/passkeys/register/finish?name=${encodeURIComponent(deviceName())}`, { raw: JSON.stringify(credential) });
}

export async function signOut() {
  // First, while we may still ask the server to forget this browser.
  await turnOffPush().catch(() => {});
  const s = session.get();
  if (s) await api("/v1/auth/logout", { body: { refresh_token: s.refresh_token } }).catch(() => {});
  session.set(null);
}

function deviceName() {
  const ua = navigator.userAgent;
  if (/iPhone|iPad/.test(ua)) return "iPhone or iPad";
  if (/Android/.test(ua)) return "Android browser";
  if (/Mac/.test(ua)) return "Mac";
  if (/Windows/.test(ua)) return "Windows PC";
  return "Browser";
}
