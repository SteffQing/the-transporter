import "@fontsource-variable/inter";
import "@transporter/tokens/tokens.css";
import "./styles.css";
import * as Sentry from "@sentry/react";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { Route, Switch } from "wouter";
import { isAdmin } from "./api";
import { Shell } from "./components/Shell";
import { useSession } from "./hooks";
import { Overview } from "./pages/Overview";
import { People } from "./pages/People";
import { Checks } from "./pages/Checks";
import { SignIn } from "./pages/SignIn";
import { Trips } from "./pages/Trips";
import { Withdrawals } from "./pages/Withdrawals";

const dsn = import.meta.env.VITE_SENTRY_DSN as string | undefined;
if (dsn) Sentry.init({ dsn, environment: import.meta.env.MODE, tracesSampleRate: 0.05 });

function App() {
  const session = useSession();
  if (!session || !isAdmin(session.role)) return <SignIn />;
  return (
    <Shell>
      <Switch>
        <Route path="/" component={Overview} />
        <Route path="/checks" component={Checks} />
        <Route path="/withdrawals" component={Withdrawals} />
        <Route path="/people" component={People} />
        <Route path="/trips" component={Trips} />
        <Route>
          <p className="muted">That page doesn't exist. Use the menu to get back.</p>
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
