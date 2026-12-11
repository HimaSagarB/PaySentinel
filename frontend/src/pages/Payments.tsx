import { date, money } from "../utils/format";
import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import type { Page, Payment } from "../types";

type SearchRow = {
  id: string;
  merchant_reference: string;
  amount_paise: number;
  method: string;
  state: string;
  created_at: string;
  provider: string | null;
};
type EventRow = { event_type: string; status: string; attempts: number; created_at: string };
type AttemptRow = { provider: string; operation: string; outcome: string; created_at: string };
type StateRow = { to_state: string; reason: string; correlation_id: string; created_at: string };
type JournalRow = { id: string; source_type: string; status: string; posted_at: string };
type RecoveryRow = { status: string; attempts: number; last_error: string | null };
type RiskRow = { decision: string; score: number; reasons: string; created_at: string };
type RoutingRow = { provider_code: string; strategy: string; reason: string; created_at: string };
type RefundRow = { id: string; amount_paise: number; status: string; created_at: string };
type WebhookRow = { id: string; status: string; attempts: number; last_status: number | null; created_at: string };
type Trace = {
  payment: SearchRow;
  risk: RiskRow[];
  routing: RoutingRow[];
  attempts: AttemptRow[];
  states: StateRow[];
  journals: JournalRow[];
  refunds: RefundRow[];
  events: EventRow[];
  webhooks: WebhookRow[];
  recovery: RecoveryRow[];
};

export default function Payments({ canRecheck = true }: { canRecheck?: boolean }) {
  const [selected, setSelected] = useState<string>();
  const [page, setPage] = useState(0);
  const [reference, setReference] = useState("");
  const [state, setState] = useState("");
  const [method, setMethod] = useState("");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const cache = useQueryClient();
  const filter = new URLSearchParams();
  if (reference.trim()) filter.set("reference", reference.trim());
  if (state) filter.set("state", state);
  if (method) filter.set("method", method);
  if (from) filter.set("from", from);
  if (to) filter.set("to", to);
  const filterString = filter.toString();
  const payments = useQuery({
    queryKey: ["payments", page, filterString],
    queryFn: () => api<Page<SearchRow>>(`/overview/payments?${filterString}&limit=10&offset=${page * 10}`),
    refetchInterval: 5000,
  });
  const trace = useQuery({
    queryKey: ["payment-trace", selected],
    queryFn: () => api<Trace>(`/overview/payments/${selected}/trace`),
    enabled: !!selected,
  });
  const recheck = useMutation({
    mutationFn: (id: string) => api<Payment>(`/payments/${id}/recheck`, post()),
    onSuccess: () => {
      void cache.invalidateQueries({ queryKey: ["payments"] });
      void cache.invalidateQueries({ queryKey: ["payment-trace"] });
    },
  });
  const change = (set: (v: string) => void, value: string) => { set(value); setPage(0); };
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Payments</h1>
          <p>Search provider-backed outcomes and inspect every step of a transaction.</p>
        </div>
      </div>
      <Notice error={payments.error ?? recheck.error} />
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Payment records</h2>
          <span className="small muted">{payments.data?.total ?? "—"} total</span>
        </div>
        <div className="filter-grid">
          <label>Order reference<input value={reference} onChange={(e) => change(setReference, e.target.value)} placeholder="Search reference" /></label>
          <label>Status<select value={state} onChange={(e) => change(setState, e.target.value)}><option value="">All</option>{["CAPTURED", "FAILED", "UNKNOWN", "PROCESSING", "AUTHORIZED", "CAPTURE_PENDING", "CANCELLED"].map((s) => <option key={s}>{s}</option>)}</select></label>
          <label>Method<select value={method} onChange={(e) => change(setMethod, e.target.value)}><option value="">All</option><option>UPI</option><option>CARD</option></select></label>
          <label>From<input type="date" value={from} onChange={(e) => change(setFrom, e.target.value)} /></label>
          <label>To<input type="date" value={to} onChange={(e) => change(setTo, e.target.value)} /></label>
          <a className="button-link" href={`/api/v1/overview/payments/export.csv?${filterString}`} download="payments.csv">Export CSV</a>
        </div>
        {payments.isPending ? <Loading /> : payments.data?.items.length ? (
          <div className="table-scroll"><table><thead><tr><th>Order reference / payment</th><th>Amount</th><th>Method</th><th>Provider</th><th>State</th><th>Action</th></tr></thead><tbody>
            {payments.data.items.map((p) => <tr key={p.id}>
              <td><button className="text-button" onClick={() => setSelected(p.id)}>{p.merchant_reference}</button><span className="reference">{p.id.slice(0, 12)} · {date(p.created_at)}</span></td>
              <td>{money(p.amount_paise)}</td><td>{p.method}</td><td>{p.provider ?? "—"}</td><td><Badge value={p.state} /></td>
              <td>{canRecheck && ["UNKNOWN", "PROCESSING", "CAPTURE_PENDING"].includes(p.state) && <button disabled={recheck.isPending} onClick={() => recheck.mutate(p.id)}>Recheck provider</button>}</td>
            </tr>)}
          </tbody></table></div>
        ) : !payments.isError ? <Empty>No payments match these filters.</Empty> : null}
        <div className="pagination">
          <button disabled={!page} onClick={() => setPage((p) => p - 1)}>Previous</button>
          <span>Page {page + 1}</span>
          <button disabled={!payments.data || (page + 1) * 10 >= payments.data.total} onClick={() => setPage((p) => p + 1)}>Next</button>
        </div>
      </section>
      {selected && <section className="panel">
        <div className="section-title"><h2>Transaction inspector</h2><button onClick={() => setSelected(undefined)}>Close</button></div>
        <p className="reference">{selected}</p>
        <Notice error={trace.error} />
        {trace.isPending ? <Loading /> : trace.data && <>
          <div className="trace-grid">
            <div><h3>State timeline</h3><ol className="timeline">{trace.data.states.map((s, i) => <li key={i}><Badge value={s.to_state} /><p>{s.reason}</p><small>{date(s.created_at)} · Correlation {s.correlation_id.slice(0, 12)}</small></li>)}</ol></div>
            <div><h3>Risk and routing</h3>{trace.data.risk.map((r, i) => <p key={`risk-${i}`} className="trace-item">Risk <Badge value={r.decision} /> · score {r.score}<br /><small>{r.reasons} · {date(r.created_at)}</small></p>)}{trace.data.routing.map((r, i) => <p key={`route-${i}`} className="trace-item">{r.provider_code} · {r.strategy}<br /><small>{r.reason} · {date(r.created_at)}</small></p>)}{!trace.data.risk.length && !trace.data.routing.length && <p className="muted">No risk or routing decision recorded.</p>}</div>
            <div><h3>Provider attempts</h3>{trace.data.attempts.length ? trace.data.attempts.map((a, i) => <p key={i} className="trace-item">{a.provider} · {a.operation} · <Badge value={a.outcome} /><br /><small>{date(a.created_at)}</small></p>) : <p className="muted">No provider attempts.</p>}</div>
            <div><h3>Posted journals</h3>{trace.data.journals.length ? trace.data.journals.map((j) => <p key={j.id} className="trace-item">{j.source_type} · <Badge value={j.status} /><br /><small className="reference">{j.id}</small></p>) : <p className="muted">No journal for this payment.</p>}</div>
            <div><h3>Refunds and webhooks</h3>{trace.data.refunds.map((r) => <p key={r.id} className="trace-item">Refund {money(r.amount_paise)} · <Badge value={r.status} /><br /><small>{date(r.created_at)}</small></p>)}{trace.data.webhooks.map((w) => <p key={w.id} className="trace-item">Webhook <Badge value={w.status} /> · {w.attempts} attempts{w.last_status ? ` · HTTP ${w.last_status}` : ""}<br /><small>{date(w.created_at)}</small></p>)}{!trace.data.refunds.length && !trace.data.webhooks.length && <p className="muted">No refunds or webhook deliveries.</p>}</div>
            <div><h3>Outbox & recovery</h3>{trace.data.events.map((e, i) => <p key={i} className="trace-item">{e.event_type} · <Badge value={e.status} /> · {e.attempts} attempts</p>)}{trace.data.recovery.map((r, i) => <p key={i} className="trace-item">Recovery: <Badge value={r.status} /> · {r.attempts} attempts {r.last_error}</p>)}{!trace.data.events.length && !trace.data.recovery.length && <p className="muted">No asynchronous work recorded.</p>}</div>
          </div>
        </>}
      </section>}
    </>
  );
}
