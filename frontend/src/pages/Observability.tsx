import { useQuery } from "@tanstack/react-query";
import { api } from "../api/client";
import { Badge, Loading, Notice } from "../components/Common";

type Snapshot = { metrics: { pending: number; claimed: number; dead_lettered: number; oldest_pending_seconds: number | null } };
const dashboards = [
  ["Payment system overview", "payment-overview", "Request rates, captured, failed and uncertain payments"],
  ["Provider health", "provider-health", "Latency, success ratio and circuit state"],
  ["Event and worker infrastructure", "event-workers", "Outbox, recovery and dead letter queues"],
  ["Webhook reliability", "webhook-reliability", "Retry backlog, delivery latency and failures"],
  ["Financial integrity", "financial-integrity", "Journal balance and reconciliation cases"],
  ["Performance and resources", "performance-resources", "HTTP latency, connections and JVM memory"],
];
export default function Observability() {
  const outbox = useQuery({ queryKey: ["observability-outbox"], queryFn: () => api<Snapshot>("/engineering/outbox"), refetchInterval: 5000 });
  return <><div className="page-heading"><div><span className="eyebrow">ENGINEERING</span><h1>Observability</h1><p>Live worker status and provisioned monitoring dashboards.</p></div></div><Notice error={outbox.error} />
    <section className="panel"><div className="section-title"><h2>Current event pipeline</h2></div>{outbox.isPending ? <Loading /> : outbox.data && <div className="overview-grid"><div className="overview-card"><span>Pending events</span><strong>{outbox.data.metrics.pending}</strong></div><div className="overview-card"><span>Claimed</span><strong>{outbox.data.metrics.claimed}</strong></div><div className="overview-card"><span>Dead lettered</span><strong>{outbox.data.metrics.dead_lettered}</strong></div><div className="overview-card"><span>Oldest pending</span><strong>{outbox.data.metrics.oldest_pending_seconds ?? 0}s</strong></div></div>}</section>
    <section className="panel"><div className="section-title"><h2>Grafana dashboards</h2><Badge value="LOCAL MONITOR" /></div><p className="small muted">Start the local monitoring profile with <code>make observability</code>. Grafana requires its local administrator login.</p><div className="dashboard-list">{dashboards.map(([title, uid, description]) => <a key={uid} href={`http://127.0.0.1:3000/d/${uid}`} target="_blank" rel="noreferrer"><strong>{title} ↗</strong><span>{description}</span></a>)}</div><p><a href="http://127.0.0.1:3000/explore?orgId=1" target="_blank" rel="noreferrer">Explore distributed traces in Tempo ↗</a></p></section>
  </>;
}
