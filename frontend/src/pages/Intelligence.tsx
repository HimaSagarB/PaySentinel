import { useState } from "react";
import { useQuery, useMutation } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { api, post } from "../api/client";
import { money } from "../utils/format";
import { Notice } from "../components/Common";
import type { Payment } from "../types";
import "./intelligence.css";
import { LlmPanel } from "../components/LlmPanel";
type Advice = {
  model: string;
  recommendation: string;
  health: number;
  attempts: number;
  retry: number;
  alternative: number;
  organic: number;
};
const percent = (n: number) => Math.round(100 * n) + "%";
export function Advisor({
  payment,
  token,
  choose,
}: {
  payment: Payment;
  token: string;
  choose: (method: string) => void;
}) {
  const advice = useQuery({
    queryKey: ["advice", payment.id, token],
    queryFn: () =>
      api<Advice>(
        "/checkout/payments/" + payment.id + "/advice",
        post(),
        token,
      ),
    retry: false,
    staleTime: Infinity,
  });
  const a = advice.data;
  if (advice.isPending) return <p role="status">Comparing recovery options…</p>;
  if (!a || a.recommendation === "MANUAL")
    return (
      <p>
        Advice unavailable. Choose manually after checking your payment status.
      </p>
    );
  const other = payment.method === "UPI" ? "CARD" : "UPI";
  const change = a.recommendation === "SWITCH";
  return (
    <div className="advice">
      <small>RECOVERY AI · {a.model} · SYNTHETIC</small>
      <h3>
        {a.recommendation === "STOP"
          ? "Pause here"
          : change
            ? "Try " + other
            : "Wait before retrying " + payment.method}
      </h3>
      <p>
        {a.attempts} failed · {percent(a.health)} recent {payment.method}{" "}
        completion (smoothed)
      </p>
      <p>
        Model estimates · Switch {percent(a.alternative)} · Retry later{" "}
        {percent(a.retry)} · Organic return {percent(a.organic)}
      </p>
      {a.recommendation !== "STOP" && (
        <button
          type="button"
          onClick={() => choose(change ? other : payment.method)}
        >
          Select {change ? other : payment.method} without paying
        </button>
      )}
      <LlmPanel key={payment.id} paymentId={payment.id} token={token} />
    </div>
  );
}
type Case = {
  id: string;
  score: number;
  volume: number;
  refunds: number;
  payouts: number;
  state: string;
  reason: string;
  model: string;
};
function Review({ item, refresh }: { item: Case; refresh: () => void }) {
  const [reason, setReason] = useState("");
  const decision = useMutation({
    mutationFn: (state: string) =>
      api("/operations/intelligence/" + item.id, post({ state, reason })),
    onSuccess: refresh,
  });
  return (
    <article className="panel">
      <h3>
        {item.state} · {item.model} · {Number(item.score).toFixed(3)} anomaly
        score
      </h3>
      <code>{item.id}</code>
      <LlmPanel caseId={item.id} />
      <p>
        24h volume vs previous seven-day average{" "}
        {Number(item.volume).toFixed(2)}× · Refunds {percent(item.refunds)} ·
        Payouts {percent(item.payouts)} of captured value
      </p>
      {item.state === "OPEN" ? (
        <>
          <label>
            Review rationale
            <input
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              maxLength={300}
            />
          </label>
          {["ESCALATED", "DISMISSED"].map((s) => (
            <button
              key={s}
              disabled={
                reason.trim().length < 5 ||
                decision.isPending ||
                decision.isSuccess
              }
              onClick={() => decision.mutate(s)}
            >
              {s}
            </button>
          ))}
          <Notice error={decision.error} />
        </>
      ) : (
        <p>{item.reason}</p>
      )}
    </article>
  );
}
export default function Intelligence({ officer }: { officer: boolean }) {
  const stats = useQuery({
    queryKey: ["intelligence"],
    queryFn: () =>
      api<{
        advised: number;
        recovered: number;
        recovered_paise: number;
        model: string;
      }>("/overview/intelligence"),
    refetchInterval: 5000,
  });
  const cases = useQuery({
    queryKey: ["intelligence-cases"],
    queryFn: () => api<Case[]>("/operations/intelligence"),
    enabled: officer,
    refetchInterval: 5000,
  });
  const d = stats.data;
  return (
    <div className="insight">
      <small>PAYMENT OPERATIONS · {d?.model}</small>
      <h1>Recovery intelligence</h1>
      <Notice error={stats.error} />
      {d && (
        <div className="signals">
          {[
            ["Advised orders", d.advised],
            ["Later captured", d.recovered],
            ["Recovered value", money(Number(d.recovered_paise))],
            ["Completion", d.advised ? percent(d.recovered / d.advised) : "—"],
          ].map(([label, value]) => (
            <div key={label}>
              <small>{label}</small>
              <strong>{value}</strong>
            </div>
          ))}
        </div>
      )}
      <p>
        These totals include all captures after advice. They do not measure
        incremental lift.
      </p>
      <div className="advice">
        <h2>Run a controlled comparison</h2>
        <p>
          Replay synthetic failures, inspect the network and test the
          uncertainty gate.
        </p>
        <Link to="/demo">Open demo center →</Link>
      </div>
      {officer && (
        <>
          <h2>Compliance queue</h2>
          <p>
            Peak evidence per open case. A volume ratio of 1 is used without
            history. Decisions record a disposition only.
          </p>
          <button onClick={() => void cases.refetch()}>Refresh cases</button>
          <Notice error={cases.error} />
          {cases.data?.length === 0 && <p>No cases yet.</p>}
          {cases.data?.map((c) => (
            <Review key={c.id} item={c} refresh={() => void cases.refetch()} />
          ))}
        </>
      )}
    </div>
  );
}
