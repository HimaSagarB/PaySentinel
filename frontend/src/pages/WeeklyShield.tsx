import { useState, useId } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { money } from "../utils/format";
import { Notice } from "../components/Common";
import {
  CHECKOUT_COPY,
  LANG_OPTIONS,
  speakText,
  stopSpeech,
  type Lang,
} from "../utils/i18n";
import "./intelligence.css";

type Briefing = {
  model: string;
  generatedAt: string;
  summary: string;
  findings: { text: string; evidenceIds: string[] }[];
  questions: string[];
  recommendation: string;
  evidence: { id: string; kind: string; data: unknown }[];
};

type Pillar = {
  pillar: string;
  title: string;
  status: string;
  detail: string;
  adapter: string;
};

type Mandate = {
  id: string;
  label: string;
  category: string;
  amount_paise: number;
  frequency: string;
  next_debit: string;
  status: string;
  unused_days: number;
  source: string;
};

type AlertRow = {
  id: string;
  alert_type: string;
  severity: string;
  channel: string;
  payload: Record<string, unknown>;
  created_at: string;
};

type ShieldPayload = {
  simulated: boolean;
  configured: boolean;
  digest: {
    week_start: string;
    stuck_refund_paise: number;
    upcoming_mandates_paise: number;
    saved_paise: number;
    captured_week_paise: number;
    anomaly_score: number;
    leak_risk: string;
    pillars: Pillar[];
    briefing: Briefing | null;
    briefing_lang: string | null;
  };
  mandates: Mandate[];
  alerts: AlertRow[];
  adapters: { name: string; current: string; paytm: string }[];
};

export default function WeeklyShield() {
  const prefix = useId();
  const cache = useQueryClient();
  const [lang, setLang] = useState<Lang>("en");
  const [speaking, setSpeaking] = useState(false);
  const [audioMsg, setAudioMsg] = useState("");
  const query = useQuery({
    queryKey: ["weekly-shield"],
    queryFn: () => api<ShieldPayload>("/shield/weekly"),
  });
  const seed = useMutation({
    mutationFn: () => api<ShieldPayload>("/shield/seed-demo", post()),
    onSuccess: (data) => cache.setQueryData(["weekly-shield"], data),
  });
  const decide = useMutation({
    mutationFn: ({ id, action }: { id: string; action: "PAUSE" | "KEEP" }) =>
      api<ShieldPayload>(`/shield/mandates/${id}/decision`, post({ action })),
    onSuccess: (data) => cache.setQueryData(["weekly-shield"], data),
  });
  const briefing = useMutation({
    mutationFn: () =>
      api<Briefing>("/shield/weekly/briefing", post({ language: lang })),
    onSuccess: () => void query.refetch(),
  });

  const data = query.data;
  const d = data?.digest;
  const activeBriefing = briefing.data ?? d?.briefing ?? null;
  const copy = CHECKOUT_COPY[lang];

  return (
    <div className="insight">
      <small>PAYTM WEEKLY SHIELD · PRE-COMPUTED DIGEST · SYNTHETIC</small>
      <h1>Sunday money check</h1>
      <p>
        One non-transactional weekly screen combining refund monitoring,
        upcoming UPI Autopay renewals, spend anomaly scoring and a trust-gated
        bridge to Credit, Insurance and Investments.
      </p>
      <div style={{ display: "flex", gap: 8, flexWrap: "wrap", marginBottom: 16 }}>
        <button
          type="button"
          disabled={seed.isPending}
          onClick={() => seed.mutate()}
        >
          {seed.isPending ? "Loading week…" : "Load synthetic week"}
        </button>
        <div role="group" aria-label="Language" style={{ display: "flex", gap: 4 }}>
          {LANG_OPTIONS.map((opt) => (
            <button
              key={opt.code}
              type="button"
              aria-pressed={lang === opt.code}
              style={
                lang === opt.code
                  ? { background: "#075482", color: "white", borderColor: "#075482" }
                  : undefined
              }
              onClick={() => {
                stopSpeech();
                setSpeaking(false);
                setLang(opt.code);
              }}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>

      <Notice error={query.error ?? seed.error ?? decide.error ?? briefing.error} />

      {d && (
        <>
          <div className="signals">
            {[
              ["Leak risk", d.leak_risk],
              ["Refunds (7d)", money(Number(d.stuck_refund_paise))],
              ["Upcoming Autopay (7d)", money(Number(d.upcoming_mandates_paise))],
              ["Saved via pauses", money(Number(d.saved_paise))],
            ].map(([label, value]) => (
              <div key={String(label)}>
                <small>{label}</small>
                <strong>{value}</strong>
              </div>
            ))}
          </div>

          <section className="advice">
            <small>
              RESPONSIBLE AI BRIEFING · {lang.toUpperCase()} · READ-ONLY
            </small>
            <h2>Explain my week</h2>
            <p>
              Digest loads in &lt;10ms from pre-computed rows. The LLM runs only
              on demand and cites exact event and mandate IDs.
            </p>
            <button
              type="button"
              disabled={briefing.isPending}
              onClick={() => briefing.mutate()}
            >
              {briefing.isPending
                ? "Reading weekly evidence…"
                : `Explain my week (${LANG_OPTIONS.find((o) => o.code === lang)?.label})`}
            </button>
            {activeBriefing && (
              <div
                style={{
                  marginTop: 12,
                  paddingTop: 12,
                  borderTop: "1px solid #d5e6f2",
                }}
                aria-live="polite"
              >
                <div
                  style={{
                    display: "flex",
                    alignItems: "center",
                    justifyContent: "space-between",
                    gap: 8,
                    flexWrap: "wrap",
                    marginBottom: 6,
                  }}
                >
                  <small>
                    {activeBriefing.model} ·{" "}
                    {new Date(activeBriefing.generatedAt).toLocaleTimeString(
                      [],
                      { hour: "2-digit", minute: "2-digit" },
                    )}
                  </small>
                  <button
                    type="button"
                    className="compact-btn"
                    onClick={() => {
                      setAudioMsg("");
                      if (speaking) {
                        stopSpeech();
                        setSpeaking(false);
                        return;
                      }
                      const ok = speakText(activeBriefing.summary, lang, () =>
                        setSpeaking(false),
                      );
                      if (ok) setSpeaking(true);
                      else setAudioMsg(copy.audioUnavailable);
                    }}
                  >
                    {speaking ? copy.stopAudio : `🔊 ${copy.listen}`}
                  </button>
                </div>
                {audioMsg && <small>{audioMsg}</small>}
                <p
                  style={{ fontSize: 15, lineHeight: 1.55, margin: "6px 0 10px" }}
                >
                  {activeBriefing.summary}
                </p>
                <ul style={{ paddingLeft: 18, margin: "8px 0", fontSize: 14 }}>
                  {activeBriefing.findings.map((f, idx) => (
                    <li key={idx} style={{ marginBottom: 6, lineHeight: 1.5 }}>
                      {f.text}
                    </li>
                  ))}
                </ul>
                <details className="sources-drawer">
                  <summary>
                    View cited sources &amp; evidence snapshot (
                    {activeBriefing.evidence.length})
                  </summary>
                  <div style={{ margin: "10px 0" }}>
                    <strong style={{ fontSize: 13 }}>
                      Citations by finding
                    </strong>
                    <ul
                      style={{ paddingLeft: 18, margin: "4px 0", fontSize: 13 }}
                    >
                      {activeBriefing.findings.map((f, idx) => (
                        <li key={idx} style={{ marginBottom: 4 }}>
                          Point {idx + 1}:{" "}
                          {f.evidenceIds.map((id) => {
                            const short =
                              id.startsWith("mandate-")
                                ? `mandate (${id.slice(8, 12)})`
                                : id.startsWith("alert-")
                                  ? `alert (${id.slice(6, 10)})`
                                  : id;
                            return (
                              <button
                                key={id}
                                type="button"
                                className="cite-chip"
                                title={id}
                                onClick={() => {
                                  const el = document.getElementById(
                                    `${prefix}-${id}`,
                                  );
                                  el?.scrollIntoView({ block: "nearest" });
                                  el?.focus();
                                }}
                              >
                                {short}
                              </button>
                            );
                          })}
                        </li>
                      ))}
                    </ul>
                  </div>
                  <div className="evidence-scroll">
                    {activeBriefing.evidence.map((e) => (
                      <div
                        id={`${prefix}-${e.id}`}
                        key={e.id}
                        tabIndex={-1}
                        className="evidence-item"
                      >
                        <strong>
                          {e.id} · {e.kind}
                        </strong>
                        <pre
                          style={{
                            whiteSpace: "pre-wrap",
                            overflowWrap: "anywhere",
                            fontSize: 12,
                            margin: "4px 0 0",
                          }}
                        >
                          {JSON.stringify(e.data, null, 2)}
                        </pre>
                      </div>
                    ))}
                  </div>
                </details>
              </div>
            )}
          </section>

          <h2>Upcoming UPI Autopay radar</h2>
          <p>
            Mirrors Paytm&apos;s custom-label Autopay feed. Pausing an idle
            mandate here is simulated and updates the Gold SIP suggestion below.
          </p>
          {data.mandates.length === 0 ? (
            <p className="panel">
              No synthetic mandates loaded yet. Click &ldquo;Load synthetic
              week&rdquo; above to preview.
            </p>
          ) : (
            <div className="signals">
              {data.mandates.map((m) => (
                <div key={m.id}>
                  <small>
                    {m.status} · {m.category} · {m.source}
                  </small>
                  <strong>{m.label}</strong>
                  <p style={{ margin: "6px 0" }}>
                    {money(m.amount_paise)} / {m.frequency.toLowerCase()} · Next{" "}
                    {m.next_debit} · Idle {m.unused_days}d
                  </p>
                  <button
                    type="button"
                    disabled={decide.isPending || m.status === "PAUSED"}
                    onClick={() => decide.mutate({ id: m.id, action: "PAUSE" })}
                  >
                    Pause (simulate)
                  </button>
                  <button
                    type="button"
                    disabled={decide.isPending || m.status === "ACTIVE"}
                    onClick={() => decide.mutate({ id: m.id, action: "KEEP" })}
                  >
                    Keep active
                  </button>
                </div>
              ))}
            </div>
          )}

          <h2>Trust-gated bridge across Paytm&apos;s 4 pillars</h2>
          <div className="signals">
            {d.pillars.map((p) => (
              <div
                key={p.pillar}
                style={
                  p.status === "SUPPRESSED"
                    ? { background: "#fff6f2", borderColor: "#f0c8b8" }
                    : p.status === "READY"
                      ? { background: "#f0fbf6", borderColor: "#b4e0ca" }
                      : undefined
                }
              >
                <small>
                  {p.pillar} · {p.status}
                </small>
                <strong style={{ fontSize: 17 }}>{p.title}</strong>
                <p style={{ margin: "8px 0" }}>{p.detail}</p>
                <small>Adapter: {p.adapter}</small>
              </div>
            ))}
          </div>

          <h2>UPI Circle &amp; Sentinel alert hooks</h2>
          <p>
            Checkout timeouts (UNKNOWN), repeated declines, and Autopay renewals
            emit structured rows here instead of rebuilding Paytm&apos;s own
            UPI Circle delegation flow.
          </p>
          {data.alerts.length === 0 ? (
            <p className="panel">
              No guardian or renewal alerts emitted yet. Trigger an UNKNOWN
              checkout timeout or load a synthetic week.
            </p>
          ) : (
            <div className="panel">
              {data.alerts.map((a) => (
                <div
                  key={a.id}
                  style={{
                    borderLeft: "3px solid #009bc0",
                    paddingLeft: 12,
                    marginBottom: 10,
                  }}
                >
                  <small>
                    {a.alert_type} · {a.severity} · {a.channel} ·{" "}
                    {new Date(a.created_at).toLocaleString()}
                  </small>
                  <pre
                    style={{
                      margin: "4px 0",
                      whiteSpace: "pre-wrap",
                      overflowWrap: "anywhere",
                      fontSize: 12,
                    }}
                  >
                    {JSON.stringify(a.payload)}
                  </pre>
                </div>
              ))}
            </div>
          )}

          <details className="panel" style={{ marginTop: 18 }}>
            <summary style={{ cursor: "pointer", fontWeight: 700 }}>
              Paytm integration &amp; scale adapters (77M MTUs / 1.51Cr merchants)
            </summary>
            <ul>
              {data.adapters.map((ad) => (
                <li key={ad.name}>
                  <strong>{ad.name}:</strong> {ad.current} →{" "}
                  <code>{ad.paytm}</code>
                </li>
              ))}
            </ul>
            <p>
              Hot payment path stays deterministic with zero LLM dependency.
              Weekly digests are materialized off-peak per partition so app open
              reads a single indexed row; LLM calls run only when requested.
            </p>
          </details>
        </>
      )}
    </div>
  );
}
