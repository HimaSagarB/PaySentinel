import { useQuery } from "@tanstack/react-query";
import {
  ArrowUpRight,
  Check,
  Database,
  GitBranch,
  RefreshCw,
  ShieldCheck,
  Terminal,
} from "lucide-react";

async function readiness(): Promise<string> {
  const response = await fetch("/actuator/health/readiness", {
    headers: { Accept: "application/json" },
  });
  if (!response.ok)
    throw new Error(`Backend is not ready (HTTP ${response.status}).`);
  const body: unknown = await response.json();
  if (
    typeof body !== "object" ||
    body === null ||
    !("status" in body) ||
    body.status !== "UP"
  ) {
    throw new Error("Backend did not report readiness.");
  }
  return body.status;
}

export default function Foundation() {
  const health = useQuery({
    queryKey: ["readiness"],
    queryFn: readiness,
    retry: false,
    refetchInterval: 15_000,
  });
  return (
    <div className="shell">
      <aside>
        <a className="brand" href="/">
          <ShieldCheck size={28} /> PaySentinel<span>LAB</span>
        </a>
        <p className="nav-label">WORKSPACE</p>
        <div className="nav-current">
          <Terminal size={17} /> Foundation
        </div>
        <div className="aside-note">
          <span className="tiny-dot" /> Simulation environment
          <p>
            Synthetic transactions only.
            <br />
            No real money movement.
          </p>
        </div>
      </aside>
      <div className="workspace">
        <header>
          <span>
            Engineering workspace <span className="slash">/</span> Foundation
          </span>
          <span className="environment">LOCAL DEVELOPMENT</span>
        </header>
        <main>
          <div className="eyebrow">PAYMENT INFRASTRUCTURE / PHASE 0</div>
          <h1>
            Correctness starts
            <br />
            with the foundation.
          </h1>
          <p className="intro">
            A financial system should remain explainable when its dependencies
            fail. This workspace begins with explicit states, durable records
            and verifiable boundaries.
          </p>
          <div className="status-panel">
            <div className="status-icon">
              <Database size={24} />
            </div>
            <div className="status-copy">
              <h2>Core service readiness</h2>
              <p aria-live="polite">
                {health.isPending
                  ? "Checking the backend and PostgreSQL connection…"
                  : health.isError
                    ? health.error.message
                    : "Backend is ready. PostgreSQL connectivity check passed."}
              </p>
            </div>
            <span
              className={`status-badge ${health.isSuccess ? "ready" : "pending"}`}
            >
              {health.isPending
                ? "CHECKING"
                : health.isError
                  ? "UNAVAILABLE"
                  : "READY"}
            </span>
            <button
              aria-label="Refresh service readiness"
              title="Refresh service readiness"
              onClick={() => void health.refetch()}
              disabled={health.isFetching}
            >
              <RefreshCw
                size={17}
                className={health.isFetching ? "spin" : ""}
              />
            </button>
          </div>
          <section className="principles">
            <article>
              <span className="number">01</span>
              <h2>One source of truth</h2>
              <p>
                PostgreSQL owns financial records. Caches and message brokers
                will support the core without replacing its guarantees.
              </p>
            </article>
            <article>
              <span className="number">02</span>
              <h2>Uncertainty is a state</h2>
              <p>
                A lost response cannot prove failure. Unknown outcomes must be
                resolved with the original provider before another debit.
              </p>
            </article>
            <article>
              <span className="number">03</span>
              <h2>Evidence before claims</h2>
              <p>
                Reliability results will come from persisted records and
                repeatable experiments. No fabricated metrics or success counts.
              </p>
            </article>
          </section>
          <section className="next">
            <div>
              <span className="eyebrow">IMPLEMENTATION BOUNDARY</span>
              <h2>A verified foundation. A growing financial lifecycle.</h2>
              <p>
                Merchant authentication, orders, hosted checkout and Provider
                Alpha are available in the merchant workspace. Ledger posting
                and automatic recovery workers remain pending.
              </p>
            </div>
            <GitBranch size={28} />
          </section>
          <div className="footer-line">
            <span>
              <Check size={15} /> Explicit implementation status
            </span>
            <a
              href="/actuator/health/readiness"
              target="_blank"
              rel="noreferrer"
            >
              Inspect readiness response <ArrowUpRight size={15} />
            </a>
          </div>
        </main>
        <footer>
          PaySentinel{" "}
          <span>
            Engineering financial correctness when distributed systems fail.
          </span>
        </footer>
      </div>
    </div>
  );
}
