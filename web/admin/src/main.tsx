import "@fontsource-variable/inter";
import "@transporter/tokens/tokens.css";
import "./styles.css";
import * as Sentry from "@sentry/react";
import { StrictMode, useEffect } from "react";
import { createRoot } from "react-dom/client";
import { Route, Switch } from "wouter";
import { api, isAdmin, session as store } from "./api";
import { signOut } from "./auth";
import { Shell } from "./components/Shell";
import { useSession } from "./hooks";
import { Account } from "./pages/Account";
import { Activity } from "./pages/Activity";
import { Admins } from "./pages/Admins";
import { Checks } from "./pages/Checks";
import { Overview } from "./pages/Overview";
import { People } from "./pages/People";
import { Person } from "./pages/Person";
import { Rules } from "./pages/Rules";
import { SignIn } from "./pages/SignIn";
import { Trips } from "./pages/Trips";
import { Routes } from "./pages/Routes";
import { Withdrawals } from "./pages/Withdrawals";
import { keepPushAlive } from "./push";
import { initTheme } from "./theme";

initTheme();

const dsn = import.meta.env.VITE_SENTRY_DSN as string | undefined;
if (dsn) Sentry.init({ dsn, environment: import.meta.env.MODE, tracesSampleRate: 0.05 });

/** The role was saved at sign-in and may have changed since: ask again on every visit. */
function useFreshRole(userId: string | undefined) {
  useEffect(() => {
    if (!userId) return;
    keepPushAlive();
    api<{ admin_role: string | null }>("/v1/me")
      .then((me) => {
        const s = store.get();
        if (!s || s.user_id !== userId || s.admin_role === me.admin_role) return;
        if (isAdmin(me.admin_role)) store.set({ ...s, admin_role: me.admin_role });
        else signOut();
      })
      .catch(() => {}); // offline: the page itself will say so
  }, [userId]);
}

function App() {
  const session = useSession();
  useFreshRole(session?.user_id);
  if (!session || !isAdmin(session.admin_role)) return <SignIn />;
  return (
    <Shell>
      <Switch>
        <Route path="/" component={Overview} />
        <Route path="/checks" component={Checks} />
        <Route path="/withdrawals" component={Withdrawals} />
        <Route path="/people" component={People} />
        <Route path="/people/:id">{(p) => <Person key={p.id} id={p.id} />}</Route>
        <Route path="/trips" component={Trips} />
        <Route path="/rules" component={Rules} />
        <Route path="/routes" component={Routes} />
        {session.admin_role === "super_admin" && <Route path="/activity" component={Activity} />}
        {session.admin_role === "super_admin" && <Route path="/admins" component={Admins} />}
        <Route path="/account" component={Account} />
        <Route>
          <div className="empty">
            <img src="/art/quiet.webp" alt="" width="160" height="120" />
            <p>That page doesn't exist. Use the menu to get back.</p>
          </div>
        </Route>
      </Switch>
    </Shell>
  );
}

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <Sentry.ErrorBoundary fallback={<p className="error-note">Something broke on this screen. Reload the page to continue.</p>}>
      <App />
    </Sentry.ErrorBoundary>
  </StrictMode>,
);
