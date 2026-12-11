import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date } from "../utils/format";
type ProviderHealth = {
  routing: {
    policy: { strategy: string; preferredProvider: string };
    configurations: { providerCode: string; enabled: boolean; weight: number }[];
    recentDecisions: { payment_id: string; provider_code: string; reason: string; created_at: string }[];
    circuits: Record<string, string>;
  };
  samples: { provider_code: string; operation: string; outcome: string; latency_ms: number; created_at: string }[];
  circuitEvents: { provider_code: string; from_state: string; to_state: string; created_at: string }[];
};
type Job = {
  id: string;
  operation_kind: string;
  operation_id: string;
  status: string;
  attempts: number;
  last_error: string | null;
};
type Outbox = {
  id: string;
  event_type: string;
  status: string;
  attempts: number;
  last_error: string | null;
};
type Snapshot = {
  metrics: {
    pending: number;
    claimed: number;
    dead_lettered: number;
    oldest_pending_seconds: number | null;
  };
  items: Outbox[];
};
export default function Engineering() {
  const cache = useQueryClient();
  const jobs = useQuery({
    queryKey: ["recovery-jobs"],
    queryFn: () => api<Job[]>("/engineering/recovery-jobs"),
    refetchInterval: 5000,
  });
  const outbox = useQuery({
    queryKey: ["outbox"],
    queryFn: () => api<Snapshot>("/engineering/outbox"),
    refetchInterval: 5000,
  });
  const providers = useQuery({
    queryKey: ["provider-health"],
    queryFn: () => api<ProviderHealth>("/engineering/providers/health"),
    refetchInterval: 5000,
  });
  const recheck = useMutation({
    mutationFn: (id: string) =>
      api(`/engineering/recovery-jobs/${id}/recheck`, post()),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["recovery-jobs"] }),
  });
  const replay = useMutation({
    mutationFn: (id: string) => api(`/engineering/outbox/${id}/replay`, post()),
    onSuccess: () => void cache.invalidateQueries({ queryKey: ["outbox"] }),
  });
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">ENGINEERING</span>
          <h1>Reliability</h1>
          <p>Inspect recovery attempts and event publication.</p>
        </div>
      </div>
      <Notice
        error={jobs.error ?? outbox.error ?? providers.error ?? recheck.error ?? replay.error}
      />
      <section className="panel table-panel">
        <div className="section-title"><h2>Provider health and routing</h2><span className="small muted">{providers.data?.routing.policy.strategy ?? "—"} routing</span></div>
        {providers.isPending ? <Loading /> : providers.data && <>
          <div className="table-scroll"><table><thead><tr><th>Provider</th><th>Enabled</th><th>Weight</th><th>Circuit</th><th>Recent success</th><th>Average latency</th><th>Health poll</th></tr></thead><tbody>
            {providers.data.routing.configurations.map((provider) => {
              const samples = providers.data.samples.filter((s) => s.provider_code === provider.providerCode && s.operation !== "HEALTH");
              const health = providers.data.samples.find((s) => s.provider_code === provider.providerCode && s.operation === "HEALTH");
              const success = samples.length ? Math.round(samples.filter((s) => s.outcome === "SUCCESS").length / samples.length * 100) : null;
              const latency = samples.length ? Math.round(samples.reduce((sum, s) => sum + s.latency_ms, 0) / samples.length) : null;
              return <tr key={provider.providerCode}><td>{provider.providerCode}</td><td>{provider.enabled ? "Yes" : "No"}</td><td>{provider.weight}</td><td><Badge value={providers.data.routing.circuits[provider.providerCode]} /></td><td>{success === null ? "No samples" : `${success}%`}</td><td>{latency === null ? "No samples" : `${latency} ms`}</td><td>{health ? <Badge value={health.outcome} /> : "Not polled"}</td></tr>;
            })}
          </tbody></table></div>
          <h3>Recent routing decisions</h3>
          {providers.data.routing.recentDecisions.length ? <div className="table-scroll"><table><thead><tr><th>Payment</th><th>Provider</th><th>Reason</th><th>Time</th></tr></thead><tbody>{providers.data.routing.recentDecisions.slice(0, 10).map((decision) => <tr key={decision.payment_id}><td className="reference">{decision.payment_id.slice(0, 12)}</td><td>{decision.provider_code}</td><td>{decision.reason}</td><td>{date(decision.created_at)}</td></tr>)}</tbody></table></div> : <Empty>No routing decisions yet.</Empty>}
          <h3>Circuit transitions</h3>
          {providers.data.circuitEvents.length ? providers.data.circuitEvents.slice(0, 8).map((event, index) => <p className="trace-item" key={index}>{event.provider_code}: {event.from_state} → {event.to_state} · {date(event.created_at)}</p>) : <p className="muted">No circuit transitions recorded.</p>}
        </>}
      </section>
      <section className="panel">
        <div className="section-title">
          <h2>Outbox</h2>
        </div>
        <p>
          Pending {outbox.data?.metrics.pending ?? "—"} · Claimed{" "}
          {outbox.data?.metrics.claimed ?? "—"} · Dead lettered{" "}
          {outbox.data?.metrics.dead_lettered ?? "—"} · Oldest pending{" "}
          {outbox.data?.metrics.oldest_pending_seconds ?? "—"} seconds
        </p>
        {outbox.isPending ? (
          <Loading />
        ) : !outbox.data?.items.length ? (
          <Empty>
            <strong>No events</strong>
            <p>Committed financial events appear here.</p>
          </Empty>
        ) : (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Event</th>
                  <th>State</th>
                  <th>Attempts</th>
                  <th>Error</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {outbox.data.items.map((e) => (
                  <tr key={e.id}>
                    <td className="reference">
                      {e.event_type}
                      <br />
                      {e.id.slice(0, 12)}
                    </td>
                    <td>
                      <Badge value={e.status} />
                    </td>
                    <td>{e.attempts}</td>
                    <td>{e.last_error ?? "—"}</td>
                    <td>
                      {e.status === "DEAD_LETTERED" && (
                        <button onClick={() => replay.mutate(e.id)}>
                          Replay
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Recovery jobs</h2>
        </div>
        {jobs.isPending ? (
          <Loading />
        ) : !jobs.data?.length ? (
          <Empty>
            <strong>No recovery jobs</strong>
            <p>Uncertain operations are discovered automatically.</p>
          </Empty>
        ) : (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Operation</th>
                  <th>Status</th>
                  <th>Attempts</th>
                  <th>Last result</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {jobs.data.map((j) => (
                  <tr key={j.id}>
                    <td className="reference">
                      {j.operation_kind} · {j.operation_id.slice(0, 12)}
                    </td>
                    <td>
                      <Badge value={j.status} />
                    </td>
                    <td>{j.attempts}</td>
                    <td>{j.last_error ?? "—"}</td>
                    <td>
                      {["PENDING", "ESCALATED"].includes(j.status) && (
                        <button onClick={() => recheck.mutate(j.id)}>
                          Recheck
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  );
}
