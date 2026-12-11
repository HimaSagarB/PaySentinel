import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date } from "../utils/format";

type Configuration = { scenarios: string[]; executionEnabled: boolean };
type Run = { running: boolean; id?: string; startedAt?: string; exitCode?: number };
type Summary = { id: string; scenario: string; status: string; startedAt: string };
type Report = {
  runId?: string; scenario?: string; status?: string; startedAt?: string; finishedAt?: string;
  config?: { seed: number; count: number; project: string; amountPaise?: number; provider?: string; concurrency?: number; faultDurationMs?: number; routingStrategy?: string };
  environment?: { gitCommit: string | null; sourceSha256: string };
  metrics?: Record<string, unknown>;
  timeline?: Record<string, unknown>[];
  invariants?: Record<string, { status: string; observed?: { detail?: string } }>;
  error?: string;
  scenarios?: { scenario: string; status: string }[];
};
const pretty = (value: unknown) => typeof value === "object" ? JSON.stringify(value) : String(value);
const label = (value: string) => value.replaceAll(/([a-z])([A-Z])/g, "$1 $2").replaceAll("_", " ");

export default function Lab() {
  const cache = useQueryClient();
  const [scenario, setScenario] = useState("duplicate_payment_storm");
  const [seed, setSeed] = useState(7);
  const [count, setCount] = useState(10);
  const [timeout, setTimeout] = useState(600);
  const [amountPaise, setAmountPaise] = useState(100000);
  const [provider, setProvider] = useState("ALPHA");
  const [concurrency, setConcurrency] = useState(64);
  const [faultDurationMs, setFaultDurationMs] = useState(400);
  const [routingStrategy, setRoutingStrategy] = useState("STATIC");
  const [selected, setSelected] = useState("");
  const config = useQuery({ queryKey: ["lab-config"], queryFn: () => api<Configuration>("/engineering/lab/configuration") });
  const active = useQuery({ queryKey: ["lab-active"], queryFn: () => api<Run>("/engineering/lab/runs/active"), refetchInterval: 3000 });
  const reports = useQuery({ queryKey: ["lab-reports"], queryFn: () => api<Summary[]>("/engineering/lab/reports"), refetchInterval: 5000 });
  const report = useQuery({ queryKey: ["lab-report", selected], queryFn: () => api<Report>(`/engineering/lab/reports/${selected}`), enabled: !!selected });
  const start = useMutation({
    mutationFn: () => api<Run>("/engineering/lab/runs", post({ scenario, seed, count, timeoutSeconds: timeout, amountPaise, provider, concurrency, faultDurationMs, routingStrategy })),
    onSuccess: () => { void cache.invalidateQueries({ queryKey: ["lab-active"] }); void cache.invalidateQueries({ queryKey: ["lab-reports"] }); },
  });
  const metrics = report.data?.metrics ?? {};
  const defective = metrics.defective as Record<string, unknown> | undefined;
  const corrected = metrics.corrected as Record<string, unknown> | undefined;
  const configurable = ["duplicate_payment_storm", "mixed_workload", "network_latency_and_interruption"].includes(scenario);
  const chooseScenario = (value: string) => {
    setScenario(value); setAmountPaise(100000); setProvider("ALPHA"); setConcurrency(64);
    setFaultDurationMs(400); setRoutingStrategy("STATIC");
    setCount(value === "duplicate_payment_storm" ? 1000 : value === "mixed_workload" || value === "differential_reference" ? 20 : value === "duplicate_event_delivery" ? 3 : value === "concurrent_refunds" || value === "concurrent_settlements" ? 2 : 1);
  };
  return <>
    <div className="page-heading"><div><span className="eyebrow">ENGINEERING · ISOLATED CONTAINERS</span><h1>Reliability lab</h1><p>Run bounded synthetic faults and inspect measured financial invariants.</p></div></div>
    <Notice error={config.error ?? active.error ?? reports.error ?? report.error ?? start.error} />
    <section className="panel">
      <div className="section-title"><h2>Experiment configuration</h2><span className="small muted">Each run uses a new isolated Compose project.</span></div>
      <div className="filter-grid">
        <label>Fault scenario<select value={scenario} onChange={(e) => chooseScenario(e.target.value)}>{config.data?.scenarios.map((name) => <option value={name} key={name}>{label(name)}</option>)}</select></label>
        <label>Requests<input type="number" min="1" max="1000" value={count} onChange={(e) => setCount(Number(e.target.value))} /></label>
        {configurable && <label>Amount, paise<input type="number" min="20000" max="100000000" value={amountPaise} onChange={(e) => setAmountPaise(Number(e.target.value))} /></label>}
        {["duplicate_payment_storm", "mixed_workload"].includes(scenario) && <><label>Target provider<select value={provider} onChange={(e) => setProvider(e.target.value)}><option>ALPHA</option><option>BETA</option><option>GAMMA</option></select></label><label>Concurrency<input type="number" min="1" max="64" value={concurrency} onChange={(e) => setConcurrency(Number(e.target.value))} /></label></>}
        {scenario === "mixed_workload" && <label>Routing strategy<select value={routingStrategy} onChange={(e) => setRoutingStrategy(e.target.value)}><option>STATIC</option><option>ROUND_ROBIN</option><option>HEALTH_AWARE</option></select></label>}
        {scenario === "network_latency_and_interruption" && <label>Injected latency, ms<input type="number" min="200" max="2000" value={faultDurationMs} onChange={(e) => setFaultDurationMs(Number(e.target.value))} /></label>}
        <label>Random seed<input type="number" min="0" max="2147483647" value={seed} onChange={(e) => setSeed(Number(e.target.value))} /></label>
        <label>Timeout, seconds<input type="number" min="60" max="900" value={timeout} onChange={(e) => setTimeout(Number(e.target.value))} /></label>
        <button className="primary" disabled={!config.data?.executionEnabled || !!active.data?.running || start.isPending || count < 1 || count > 1000 || seed < 0 || amountPaise < 20000 || amountPaise > 100000000 || concurrency < 1 || concurrency > 64 || faultDurationMs < 200 || faultDurationMs > 2000 || timeout < 60 || timeout > 900} onClick={() => start.mutate()}>Run isolated scenario</button>
      </div>
      {!config.data?.executionEnabled && <p className="small muted">Execution is available when the backend runs on the local host with Docker. This server offers read-only reports.</p>}
      {active.data?.running && <p role="status">Running since {date(active.data.startedAt!)} · New reports appear after the scenario finishes.</p>}
    </section>
    <section className="panel table-panel">
      <div className="section-title"><h2>Experiment reports</h2><button onClick={() => void reports.refetch()}>Refresh</button></div>
      {reports.isPending ? <Loading /> : reports.data?.length ? <div className="table-scroll"><table><thead><tr><th>Scenario</th><th>Status</th><th>Started</th><th>Report</th></tr></thead><tbody>{reports.data.map((r) => <tr key={r.id}><td>{label(r.scenario)}</td><td><Badge value={r.status} /></td><td>{r.startedAt ? date(r.startedAt) : "—"}</td><td><button onClick={() => setSelected(r.id)}>Inspect</button></td></tr>)}</tbody></table></div> : <Empty>No experiments recorded. Run a scenario on the local host.</Empty>}
    </section>
    {selected && <section className="panel">
      <div className="section-title"><h2>{label(report.data?.scenario ?? "Experiment result")}</h2><button onClick={() => setSelected("")}>Close</button></div>
      {report.isPending ? <Loading /> : report.data && <>
        <p><Badge value={report.data.status ?? "INDEX"} /> · Seed {report.data.config?.seed ?? "—"} · Workload {report.data.config?.count ?? "—"} · Provider {report.data.config?.provider ?? "ALPHA"} · Amount {report.data.config?.amountPaise ?? 100000} paise · Git {report.data.environment?.gitCommit?.slice(0, 12) ?? "uncommitted"}</p>
        {report.data.error && <p role="alert">{report.data.error}</p>}
        <p><a className="button-link" href={`/api/v1/engineering/lab/reports/${selected}.md`} download>Download Markdown</a> <a className="button-link" href={`/api/v1/engineering/lab/reports/${selected}`} download={`${selected}.json`}>Download JSON</a></p>
        {defective && corrected && <div className="trace-grid"><div><h3>Defective reference</h3>{Object.entries(defective).filter(([key]) => !["checks", "violations", "source"].includes(key)).map(([key, value]) => <p className="trace-item" key={key}>{label(key)}: {pretty(value)}</p>)}<p>Violations: {pretty(defective.violations)}</p></div><div><h3>Corrected PaySentinel</h3>{Object.entries(corrected).filter(([key]) => !["checks", "refundStatuses", "paymentId"].includes(key)).map(([key, value]) => <p className="trace-item" key={key}>{label(key)}: {pretty(value)}</p>)}</div></div>}
        <h3>Measured results</h3><div className="trace-grid">{Object.entries(metrics).filter(([key]) => !["defective", "corrected", "rootCauses", "corrections"].includes(key)).map(([key, value]) => <p className="trace-item" key={key}><strong>{label(key)}</strong><br />{pretty(value)}</p>)}</div>
        {!!report.data.invariants && <><h3>Financial invariants</h3><div className="invariant-list">{Object.entries(report.data.invariants).map(([key, value]) => <div className="invariant-row" key={key}><span>{label(key)}</span><Badge value={value.status} /></div>)}</div></>}
        {!!report.data.timeline?.length && <><h3>Fault and recovery timeline</h3><ol className="timeline">{report.data.timeline.map((entry, i) => <li key={i}><strong>{label(String(entry.action ?? "event"))}</strong><p>{pretty(entry)}</p></li>)}</ol></>}
        {!!report.data.scenarios?.length && <><h3>Suite outcomes</h3>{report.data.scenarios.map((item) => <p key={item.scenario}>{label(item.scenario)} · <Badge value={item.status} /></p>)}</>}
      </>}
    </section>}
  </>;
}
