import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date, money } from "../utils/format";

type Policy = { enabled: boolean; highAmountPaise: number; reviewScore: number; blockScore: number; merchantLimit: number; instrumentLimit: number; ipLimit: number; customerLimit: number; windowSeconds: number };
type Review = { id: string; order_id: string; status: string; created_at: string; score: number; reasons: string[] };
type Routing = { policy: { strategy: string; preferredProvider: string }; configurations: { providerCode: string; enabled: boolean; weight: number }[] };

export default function RiskControls() {
  const cache = useQueryClient();
  const [reason, setReason] = useState("");
  const [strategy, setStrategy] = useState("");
  const [preferred, setPreferred] = useState("");
  const risk = useQuery({ queryKey: ["risk-policy"], queryFn: () => api<Policy>("/operations/risk/policy") });
  const reviews = useQuery({ queryKey: ["risk-reviews"], queryFn: () => api<Review[]>("/operations/risk/reviews"), refetchInterval: 5000 });
  const routing = useQuery({ queryKey: ["routing-policy"], queryFn: () => api<Routing>("/operations/providers/routing") });
  const saveRisk = useMutation({ mutationFn: (value: Policy) => api<Policy>("/operations/risk/policy", { method: "PUT", body: JSON.stringify(value) }), onSuccess: () => void cache.invalidateQueries({ queryKey: ["risk-policy"] }) });
  const saveRouting = useMutation({ mutationFn: () => api("/operations/providers/policy", post({ strategy: strategy || routing.data?.policy.strategy, preferredProvider: preferred || routing.data?.policy.preferredProvider })), onSuccess: () => void cache.invalidateQueries({ queryKey: ["routing-policy"] }) });
  const resolve = useMutation({ mutationFn: ({ id, action }: { id: string; action: string }) => api(`/operations/risk/reviews/${id}/${action}`, post({ reason })), onSuccess: () => { setReason(""); void cache.invalidateQueries({ queryKey: ["risk-reviews"] }); } });
  return <>
    <div className="page-heading"><div><span className="eyebrow">FINANCIAL OPERATIONS</span><h1>Risk controls</h1><p>Review synthetic payment risk and provider routing policies.</p></div></div>
    <Notice error={risk.error ?? reviews.error ?? routing.error ?? saveRisk.error ?? saveRouting.error ?? resolve.error} />
    <section className="panel"><div className="section-title"><h2>Risk policy</h2></div>
      {risk.isPending ? <Loading /> : risk.data && <><p>Enabled: <Badge value={risk.data.enabled ? "ACTIVE" : "DISABLED"} /> · High amount {money(risk.data.highAmountPaise)} · Review score {risk.data.reviewScore} · Block score {risk.data.blockScore} · Window {risk.data.windowSeconds}s</p><p className="small muted">Merchant {risk.data.merchantLimit}, instrument {risk.data.instrumentLimit}, IP {risk.data.ipLimit}, customer {risk.data.customerLimit} requests per window.</p><button disabled={saveRisk.isPending} onClick={() => saveRisk.mutate({ ...risk.data!, enabled: !risk.data!.enabled })}>{risk.data.enabled ? "Disable" : "Enable"} risk policy</button></>}
    </section>
    <section className="panel"><div className="section-title"><h2>Provider routing</h2></div>
      {routing.isPending ? <Loading /> : routing.data && <div className="filter-grid"><label>Strategy<select value={strategy || routing.data.policy.strategy} onChange={(e) => setStrategy(e.target.value)}><option>STATIC</option><option>ROUND_ROBIN</option><option>HEALTH_AWARE</option></select></label><label>Preferred provider<select value={preferred || routing.data.policy.preferredProvider} onChange={(e) => setPreferred(e.target.value)}>{["ALPHA", "BETA", "GAMMA"].map((name) => <option key={name}>{name}</option>)}</select></label><button disabled={saveRouting.isPending} onClick={() => saveRouting.mutate()}>Save routing policy</button></div>}
    </section>
    <section className="panel table-panel"><div className="section-title"><h2>Risk reviews</h2></div>
      <label>Review reason<input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Document evidence before deciding" /></label>
      {reviews.isPending ? <Loading /> : reviews.data?.length ? <div className="table-scroll"><table><thead><tr><th>Order</th><th>Score</th><th>Reasons</th><th>Status</th><th>Created</th><th>Decision</th></tr></thead><tbody>{reviews.data.map((review) => <tr key={review.id}><td className="reference">{review.order_id.slice(0, 12)}</td><td>{review.score}</td><td>{review.reasons?.join(", ")}</td><td><Badge value={review.status} /></td><td>{date(review.created_at)}</td><td>{review.status === "PENDING" && <div className="action-pair"><button disabled={reason.trim().length < 10 || resolve.isPending} onClick={() => resolve.mutate({ id: review.id, action: "approve" })}>Approve</button><button disabled={reason.trim().length < 10 || resolve.isPending} onClick={() => resolve.mutate({ id: review.id, action: "deny" })}>Deny</button></div>}</td></tr>)}</tbody></table></div> : <Empty>No reviews for this tenant.</Empty>}
    </section>
  </>;
}
