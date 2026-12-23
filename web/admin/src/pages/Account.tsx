// Your own things: alerts in this browser, a passkey, signing out.
import { useState } from "react";
import { Link } from "wouter";
import { addPasskey, signOut } from "../auth";
import { ErrorNote, PageHead } from "../components/ui";
import { useApi, useIsSuper } from "../hooks";
import { pushConfigured, pushState, turnOffPush, turnOnPush } from "../push";

export function Account() {
  const me = useApi<{ email: string; full_name: string }>("/v1/me");
  const isSuper = useIsSuper();
  const [note, setNote] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function passkey() {
    setNote(null);
    setError(null);
    try {
      await addPasskey();
      setNote("Passkey added. Use it next time you sign in.");
    } catch (e) {
      // NotAllowedError = the person closed the browser prompt; nothing to say.
      if (e instanceof Error && e.name !== "NotAllowedError") setError(e.message);
    }
  }

  return (
    <>
      <PageHead title="Account" />
      {note && <p className="toast" role="status">{note}</p>}
      <ErrorNote message={error ?? me.error} />
      <p className="account-who">
        {me.data ? me.data.full_name || me.data.email : " "}
        <span className="muted">{[me.data?.full_name && me.data.email, isSuper ? "Super admin" : "Admin"].filter(Boolean).join(", ")}</span>
      </p>

      <Alerts isSuper={isSuper} />

      <div className="account-admins">
        <section className="section">
          <h2>Rules</h2>
          <p className="muted">Commission and refunds.{isSuper ? " Change them here." : ""}</p>
          <Link href="/rules" className="button-link">See the rules</Link>
        </section>
        <section className="section">
          <h2>Routes</h2>
          <p className="muted">The busiest routes, and searches that found no ride.</p>
          <Link href="/routes" className="button-link">See routes</Link>
        </section>
      </div>

      {isSuper && (
        <div className="account-admins">
          <section className="section">
            <h2>Activity log</h2>
            <p className="muted">What every admin did, to whom, when and why.</p>
            <Link href="/activity" className="button-link">See the log</Link>
          </section>
          <section className="section">
            <h2>Admins</h2>
            <p className="muted">Add people to this site, change what they can do, or remove them.</p>
            <Link href="/admins" className="button-link">See admins</Link>
          </section>
        </div>
      )}

      <section className="section">
        <h2>Signing in</h2>
        <div className="row">
          <button className="secondary" onClick={passkey}>Add a passkey</button>
          <button className="ghost" onClick={signOut}>Sign out</button>
        </div>
      </section>
    </>
  );
}

function Alerts({ isSuper }: { isSuper: boolean }) {
  const [state, setState] = useState(pushState);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const what = isSuper ? "a check or a withdrawal" : "a check";

  async function flip() {
    setBusy(true);
    setError(null);
    try {
      await (state === "on" ? turnOffPush() : turnOnPush());
    } catch (e) {
      console.error(e);
      setError("That didn't work. Check your connection and try again.");
    } finally {
      setState(pushState());
      setBusy(false);
    }
  }

  return (
    <section className="section">
      <h2>Alerts</h2>
      {pushConfigured && state !== "unsupported" && (
        <button className="switch" role="switch" aria-checked={state === "on"} onClick={flip} disabled={busy || state === "blocked"}>
          <span>Alerts in this browser</span>
          <span className="switch-track" aria-hidden />
        </button>
      )}
      <ErrorNote message={error} />
      <p className="muted">
        {state === "on"
          ? `This browser tells you when ${what} starts waiting. You won't get emails about it.`
          : `You get an email when ${what} starts waiting, at most one every 15 minutes.`}
      </p>
      {pushConfigured && state === "blocked" && (
        <p className="muted">This browser is blocking notifications from this site. Allow them in the browser's settings for this site, then come back.</p>
      )}
      {pushConfigured && state !== "on" && (
        <p className="muted">
          {state === "unsupported" && "This browser can't show alerts yet. "}
          On an iPhone, add this site to your Home Screen first (Share, then Add to Home Screen) and open it from there.
        </p>
      )}
    </section>
  );
}
