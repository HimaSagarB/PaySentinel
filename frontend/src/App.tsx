import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { lazy, Suspense } from "react";
import {
  BrowserRouter,
  Link,
  NavLink,
  Navigate,
  Route,
  Routes,
} from "react-router-dom";
import {
  KeyRound,
  Landmark,
  RotateCcw,
  Building2,
  ScanSearch,
  LogOut,
  ReceiptText,
  ShieldCheck,
  WalletCards,
  Webhook,
  Activity,
  LayoutDashboard,
  FlaskConical,
  ShieldAlert,
  ScrollText,
  ChartNoAxesCombined,
  Wallet,
} from "lucide-react";
import { api, ApiError, post } from "./api/client";
import { Loading, Notice } from "./components/Common";
import type { Profile } from "./types";
import Auth from "./pages/Auth";
import Orders from "./pages/Orders";
import Payments from "./pages/Payments";
import ApiKeys from "./pages/ApiKeys";
import Checkout from "./pages/Checkout";
import Foundation from "./pages/Foundation";
import Ledger from "./pages/Ledger";
import Refunds from "./pages/Refunds";
import Settlements from "./pages/Settlements";
const Operations = lazy(() => import("./pages/Operations"));
import Webhooks from "./pages/Webhooks";
const Engineering = lazy(() => import("./pages/Engineering"));
const Demo = lazy(() => import("./pages/Demo"));
import Intelligence from "./pages/Intelligence";
import WeeklyShield from "./pages/WeeklyShield";
import Overview from "./pages/Overview";
import MoneyHome from "./pages/MoneyHome";
const Lab = lazy(() => import("./pages/Lab"));
const RiskControls = lazy(() => import("./pages/RiskControls"));
const AuditLogs = lazy(() => import("./pages/AuditLogs"));
const Observability = lazy(() => import("./pages/Observability"));

function MerchantWorkspace() {
  const cache = useQueryClient();
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => api<Profile>("/auth/me"),
    retry: false,
  });
  const logout = useMutation({
    mutationFn: () => api("/auth/logout", post()),
    onSuccess: () => {
      cache.removeQueries({ predicate: (query) => query.queryKey[0] !== "me" });
      cache.setQueryData(["me"], null);
    },
  });
  if (me.isPending)
    return (
      <main>
        <Loading />
      </main>
    );
  if (
    (me.error instanceof ApiError && me.error.status === 401) ||
    me.data === null
  )
    return <Auth />;
  if (me.error)
    return (
      <main>
        <Notice error={me.error} />
        <button onClick={() => void me.refetch()}>Retry connection</button>
      </main>
    );
  if (!me.data) return null;
  const merchant = me.data.roles.includes("MERCHANT");
  const finance = me.data.roles.some((role) =>
    ["FINANCE", "ENGINEER"].includes(role),
  );
  const engineer = me.data.roles.includes("ENGINEER");
  const auditor = me.data.roles.includes("AUDITOR");
  return (
    <div className="shell">
      <aside>
        <Link className="brand" to="/">
          <ShieldCheck size={28} />
          Paytm <b>करो</b>
        </Link>
        <p className="nav-label">PAYMENT WORKSPACE</p>
        <nav>
          <NavLink to="/money-home">
            <Wallet size={17} /> Money home
          </NavLink>
          <NavLink to="/intelligence">
            <ShieldCheck size={17} />
            Payment insights
          </NavLink>
          <NavLink to="/shield">
            <ShieldAlert size={17} />
            Weekly updates
          </NavLink>
          <NavLink to="/demo">
            <LayoutDashboard size={17} />
            Demo center
          </NavLink>
        </nav>
        {merchant && (
          <nav>
            <NavLink to="/overview">
              <LayoutDashboard size={17} />
              Overview
            </NavLink>
            <NavLink to="/orders">
              <ReceiptText size={17} />
              Orders
            </NavLink>
            <NavLink to="/payments">
              <WalletCards size={17} />
              Payments
            </NavLink>
            <NavLink to="/ledger">
              <Landmark size={17} />
              Ledger
            </NavLink>
            <NavLink to="/refunds">
              <RotateCcw size={17} />
              Refunds
            </NavLink>
            <NavLink to="/settlements">
              <Building2 size={17} />
              Settlements
            </NavLink>
            <NavLink to="/api-keys">
              <KeyRound size={17} />
              API keys
            </NavLink>
            <NavLink to="/webhooks">
              <Webhook size={17} />
              Webhooks
            </NavLink>
          </nav>
        )}
        {(finance || auditor) && (
          <nav>
            {!merchant && (
              <>
                <NavLink to="/overview">
                  <LayoutDashboard size={17} />
                  Overview
                </NavLink>
                <NavLink to="/payments">
                  <WalletCards size={17} />
                  Payments
                </NavLink>
                <NavLink to="/ledger">
                  <Landmark size={17} />
                  Ledger
                </NavLink>
              </>
            )}
            {finance && (
              <>
                <NavLink to="/operations">
                  <ScanSearch size={17} />
                  Operations
                </NavLink>
                <NavLink to="/risk">
                  <ShieldAlert size={17} />
                  Risk controls
                </NavLink>
                <NavLink to="/audit">
                  <ScrollText size={17} />
                  Audit logs
                </NavLink>
              </>
            )}
          </nav>
        )}
        {engineer && (
          <nav>
            <NavLink to="/engineering">
              <Activity size={17} />
              Reliability
            </NavLink>
            <NavLink to="/lab">
              <FlaskConical size={17} />
              Reliability lab
            </NavLink>
            <NavLink to="/observability">
              <ChartNoAxesCombined size={17} />
              Observability
            </NavLink>
          </nav>
        )}
        <div className="aside-note">
          <span className="tiny-dot" /> Simulation environment
          <p>No real money movement.</p>
          <Link to="/foundation">Service readiness ↗</Link>
        </div>
      </aside>
      <div className="workspace">
        <header>
          <span>
            {me.data.businessName}
            <span className="slash">/</span>Merchant workspace
          </span>
          <div className="user-menu">
            <span className="environment">SIMULATION</span>
            <button
              aria-label="Sign out"
              onClick={() => logout.mutate()}
              disabled={logout.isPending}
            >
              <LogOut size={16} />
            </button>
          </div>
        </header>
        <main>
          <Notice error={logout.error} />
          <Suspense fallback={<Loading />}>
            {merchant ? (
              <Routes>
                <Route path="/" element={<Navigate to="/overview" replace />} />
                <Route
                  path="/intelligence"
                  element={
                    <Intelligence officer={me.data.roles.includes("FINANCE")} />
                  }
                />
                <Route path="/money-home" element={<MoneyHome key={me.data.userId} scope={me.data.userId} workspace />} />
                <Route path="/shield" element={<WeeklyShield />} />
                <Route path="/overview" element={<Overview />} />
                <Route path="/orders" element={<Orders />} />
                <Route path="/payments" element={<Payments />} />
                <Route path="/ledger" element={<Ledger />} />
                <Route path="/refunds" element={<Refunds />} />
                <Route path="/settlements" element={<Settlements />} />
                {finance && (
                  <Route path="/operations" element={<Operations />} />
                )}
                {finance && <Route path="/risk" element={<RiskControls />} />}
                {finance && <Route path="/audit" element={<AuditLogs />} />}
                <Route path="/api-keys" element={<ApiKeys />} />
                <Route path="/webhooks" element={<Webhooks />} />
                {engineer && (
                  <Route path="/engineering" element={<Engineering />} />
                )}
                {engineer && <Route path="/lab" element={<Lab />} />}
                {engineer && (
                  <Route path="/observability" element={<Observability />} />
                )}
                <Route path="*" element={<Navigate to="/overview" replace />} />
              </Routes>
            ) : finance || auditor ? (
              <Routes>
                <Route
                  path="/intelligence"
                  element={
                    <Intelligence officer={me.data.roles.includes("FINANCE")} />
                  }
                />
                <Route path="/money-home" element={<MoneyHome key={me.data.userId} scope={me.data.userId} workspace />} />
                <Route path="/shield" element={<WeeklyShield />} />
                <Route path="/overview" element={<Overview />} />
                <Route
                  path="/payments"
                  element={<Payments canRecheck={false} />}
                />
                <Route path="/ledger" element={<Ledger />} />
                {engineer && (
                  <Route path="/engineering" element={<Engineering />} />
                )}
                {engineer && <Route path="/lab" element={<Lab />} />}
                {engineer && (
                  <Route path="/observability" element={<Observability />} />
                )}
                {finance && (
                  <Route path="/operations" element={<Operations />} />
                )}
                {finance && <Route path="/risk" element={<RiskControls />} />}
                {finance && <Route path="/audit" element={<AuditLogs />} />}
                <Route path="*" element={<Navigate to="/overview" replace />} />
              </Routes>
            ) : (
              <div className="panel">
                <h2>Read-only account</h2>
                <p>
                  Merchant write tools are unavailable for your assigned role.
                  Operations and audit interfaces arrive in later phases.
                </p>
              </div>
            )}
          </Suspense>
        </main>
        <footer>
          <span>{me.data.email}</span>
          <span>
            Paytm Karo · Hackathon simulation
          </span>
        </footer>
      </div>
    </div>
  );
}
export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route
          path="/demo"
          element={
            <Suspense fallback={<Loading />}>
              <Demo />
            </Suspense>
          }
        />
        <Route path="/money-demo" element={<MoneyHome />} />
        <Route path="/checkout" element={<Checkout />} />
        <Route path="/foundation" element={<Foundation />} />
        <Route path="*" element={<MerchantWorkspace />} />
      </Routes>
    </BrowserRouter>
  );
}
