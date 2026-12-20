import { useState } from "react";
import { useQuery, useMutation } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { api, post } from "../api/client";
import { money } from "../utils/format";
import { Notice } from "../components/Common";
import type { Payment } from "../types";
import "./intelligence.css";
import { LlmPanel } from "../components/LlmPanel";
import { CHECKOUT_COPY, type Lang } from "../utils/i18n";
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
  language = "en",
}: {
  payment: Payment;
  token: string;
  choose: (method: string) => void;
  language?: Lang;
}) {
  const copy = CHECKOUT_COPY[language];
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
      <h3>{copy.adviceHeading(a.recommendation, payment.method, other)}</h3>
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
      <LlmPanel
        key={payment.id}
        paymentId={payment.id}
        token={token}
        language={language}
      />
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
  const [packetMsg, setPacketMsg] = useState("");
  const decision = useMutation({
    mutationFn: (state: string) =>
      api("/operations/intelligence/" + item.id, post({ state, reason })),
    onSuccess: refresh,
  });
  const copyPacket = async (download: boolean) => {
    setPacketMsg("");
    try {
      const data = await api<Record<string, unknown>>(
        `/operations/intelligence/${item.id}/packet`,
      );
      const json = JSON.stringify(data, null, 2);
      if (download) {
        const blob = new Blob([json], { type: "application/json" });
        const url = URL.createObjectURL(blob);
        const a = document.createElement("a");
        a.href = url;
        a.download = `paysentinel-audit-packet-${item.id.slice(0, 8)}.json`;
        a.click();
        URL.revokeObjectURL(url);
        setPacketMsg("Audit packet downloaded.");
      } else {
        await navigator.clipboard.writeText(json);
        setPacketMsg("Audit packet copied to clipboard.");
      }
    } catch (err) {
      setPacketMsg(
        err instanceof Error ? err.message : "Could not export audit packet.",
      );
    }
  };
  return (
    <article className="panel">
      <h3>
        {item.state} · {item.model} · {Number(item.score).toFixed(3)} anomaly
        score
      </h3>
      <code>{item.id}</code>
      <div style={{ margin: "8px 0" }}>
        <button type="button" onClick={() => void copyPacket(false)}>
          Copy Audit Packet
        </button>
        <button type="button" onClick={() => void copyPacket(true)}>
          Download JSON
        </button>
        {packetMsg && <small> {packetMsg}</small>}
      </div>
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
type Segment = {
  id: string;
  label: string;
  avgTicketPaise: number;
  upiMdrBps: number;
  cardMdrBps: number;
  merchantMarginBps: number;
  avoidedTicketCostPaise: number;
  monthlyEligibleFailures: number;
};
type YieldEstimate = {
  action: string;
  method: string;
  completionProbability: number;
  expectedRecoveredGmvPaise: number;
  expectedMarginPaise: number;
  expectedRailCostPaise: number;
  expectedOpsSavedPaise: number;
  expectedNetValuePaise: number;
};
type MixYield = {
  simulated: boolean;
  calibrated: boolean;
  model: string;
  healthInput: number;
  recommendedAction: string;
  note: string;
  segment: Segment;
  segments: Segment[];
  estimates: YieldEstimate[];
};
export default function Intelligence({ officer }: { officer: boolean }) {
  const [segmentId, setSegmentId] = useState("D2C_HIGH_AOV");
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
  const mix = useQuery({
    queryKey: ["mix-yield", segmentId],
    queryFn: () => api<MixYield>(`/overview/mix-yield?segment=${segmentId}`),
  });
  const cases = useQuery({
    queryKey: ["intelligence-cases"],
    queryFn: () => api<Case[]>("/operations/intelligence"),
    enabled: officer,
    refetchInterval: 5000,
  });
  const d = stats.data;
  const m = mix.data;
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
        <small>STATEMENT 1 · NET YIELD ROUTER · SIMULATED / UNCALIBRATED</small>
        <h2>Merchant segment &amp; MDR yield defense</h2>
        <p>
          Expected Value per eligible declined checkout: Margin gained +
          Avoided ticket/ops cost − Fallback rail MDR cost.
        </p>
        {m && (
          <>
            <div style={{ display: "flex", gap: 6, flexWrap: "wrap", marginBottom: 10 }}>
              {m.segments.map((seg) => (
                <button
                  key={seg.id}
                  type="button"
                  aria-pressed={segmentId === seg.id}
                  style={
                    segmentId === seg.id
                      ? { background: "#075482", color: "white", borderColor: "#075482" }
                      : undefined
                  }
                  onClick={() => setSegmentId(seg.id)}
                >
                  {seg.label}
                </button>
              ))}
            </div>
            <p className="small">
              Avg ticket {money(m.segment.avgTicketPaise)} · UPI MDR{" "}
              {m.segment.upiMdrBps / 100}% · Card MDR{" "}
              {m.segment.cardMdrBps / 100}% · Best expected net yield:{" "}
              <strong>{m.recommendedAction}</strong>
            </p>
            <div className="signals">
              {m.estimates.map((e) => {
                const best = e.action === m.recommendedAction;
                const actionLabel =
                  e.action === "SWITCH"
                    ? `Switch to ${e.method}`
                    : e.action === "WAIT"
                      ? `Retry ${e.method} later`
                      : "Do nothing (baseline)";
                return (
                  <div
                    key={e.action}
                    style={
                      best
                        ? { background: "#eefaf4", borderColor: "#9ad9b9" }
                        : undefined
                    }
                  >
                    <small>
                      {actionLabel} · {percent(e.completionProbability)} chance
                      {best ? " · BEST" : ""}
                    </small>
                    <strong>{money(e.expectedNetValuePaise)}</strong>
                    <small style={{ letterSpacing: 0, fontWeight: 500 }}>
                      Expected net value per declined order
                    </small>
                  </div>
                );
              })}
            </div>
            <details className="sources-drawer" style={{ marginTop: 12 }}>
              <summary>How are these numbers calculated?</summary>
              <p style={{ fontSize: 13, margin: "8px 0" }}>
                <strong>1. Completion % (71% / 50% / 19%):</strong> Predicted by
                the embedded <code>{m.model}</code> model (trained on 18,000
                synthetic checkouts) using ticket size (
                {money(m.segment.avgTicketPaise)}), recent UPI rate (
                {percent(m.healthInput)}, smoothed), 1 prior failure, and failed
                method = UPI.
              </p>
              <p style={{ fontSize: 13, margin: "8px 0" }}>
                <strong>2. Illustrative segment assumptions:</strong> Merchant
                gross margin {m.segment.merchantMarginBps / 100}% · UPI MDR{" "}
                {m.segment.upiMdrBps / 100}% · Card MDR{" "}
                {m.segment.cardMdrBps / 100}% · Support cost saved per avoided
                ticket {money(m.segment.avoidedTicketCostPaise)}.
              </p>
              <ul style={{ paddingLeft: 18, fontSize: 13, margin: "6px 0" }}>
                {m.estimates.map((e) => (
                  <li key={e.action} style={{ marginBottom: 4 }}>
                    <strong>{e.action}</strong> ({percent(e.completionProbability)}
                    ): GMV {money(e.expectedRecoveredGmvPaise)} · Margin +
                    {money(e.expectedMarginPaise)} · MDR fee −
                    {money(e.expectedRailCostPaise)} · Ops saved +
                    {money(e.expectedOpsSavedPaise)} ={" "}
                    <strong>{money(e.expectedNetValuePaise)}</strong>
                  </li>
                ))}
              </ul>
              <small>{m.note}</small>
            </details>
          </>
        )}
        <Notice error={mix.error} />
      </div>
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
