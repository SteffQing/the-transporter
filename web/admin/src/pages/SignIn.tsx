import { useState, type FormEvent } from "react";
import { requestCode, signInWithPasskey, verifyCode } from "../auth";
import { ErrorNote } from "../components/ui";

export function SignIn() {
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [sent, setSent] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function run(fn: () => Promise<void>) {
    setBusy(true);
    setError(null);
    try {
      await fn();
    } catch (e) {
      // NotAllowedError: the person closed the passkey prompt.
      if (!(e instanceof Error && e.name === "NotAllowedError")) setError(e instanceof Error ? e.message : "That didn't work.");
    } finally {
      setBusy(false);
    }
  }

  const submit = (e: FormEvent) => {
    e.preventDefault();
    run(sent ? () => verifyCode(email, code) : async () => (await requestCode(email), setSent(true)));
  };

  return (
    <div className="signin">
      <div className="signin-band">
        <span className="stripes wide" aria-hidden />
        <h1>Transporter admin</h1>
      </div>
      <div className="signin-body">
        <button className="big" onClick={() => run(signInWithPasskey)} disabled={busy}>
          Sign in with passkey
        </button>
        <form className="form" onSubmit={submit}>
          <p className="muted">No passkey on this device? Use an email code.</p>
          {!sent ? (
            <label>
              Email
              <input type="email" required autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} />
            </label>
          ) : (
            <label>
              Code sent to {email}
              <input
                required
                inputMode="numeric"
                autoComplete="one-time-code"
                pattern="[0-9]{6}"
                maxLength={6}
                value={code}
                onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))}
              />
            </label>
          )}
          <button type="submit" className="ghost-strong" disabled={busy}>
            {sent ? "Sign in" : "Email me a code"}
          </button>
          {sent && (
            <button type="button" className="ghost" onClick={() => (setSent(false), setCode(""))}>
              Use a different email
            </button>
          )}
        </form>
        <ErrorNote message={error} />
      </div>
    </div>
  );
}
