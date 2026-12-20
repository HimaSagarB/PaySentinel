import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Bell, CalendarDays, RefreshCw, ShieldCheck } from "lucide-react";
import { api, post } from "../api/client";
import { Notice, Loading } from "../components/Common";
import { money } from "../utils/format";
import { LANG_OPTIONS, speakText, type Lang } from "../utils/i18n";
import { useState } from "react";

type Mandate = {
  id: string;
  label: string;
  category: string;
  amount_paise: number;
  frequency: string;
  next_debit: string;
  status: string;
  unused_days: number;
};
type Briefing = { summary: string; recommendation: string; model: string; findings?: { text: string; evidenceIds: string[] }[]; evidence?: { id: string; kind: string; data: unknown }[] };
type Pillar = { pillar: string; title: string; status: string; detail: string; adapter: string };
type AlertRow = { id: string; alert_type: string; severity: string; created_at: string; payload: Record<string, unknown> };
type ShieldPayload = {
  digest: { briefing: Briefing | null; briefing_lang: string | null; pillars: Pillar[]; saved_paise: number };
  alerts: AlertRow[];
  mandates: Mandate[];
};

function renewalName(m: Mandate) {
  const names: Record<string, string> = {
    RECHARGE: "Mobile recharge",
    BILL_PAYMENT: "Bill payment",
    SOFTWARE: "Service renewal",
    ENTERTAINMENT: "Service renewal",
    TRAVEL: "Travel pass",
  };
  return names[m.category] ?? "AutoPay renewal";
}

export default function WeeklyShield() {
  const cache = useQueryClient();
  const [lang, setLang] = useState<Lang>("en");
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
    mutationFn: () => api<Briefing>("/shield/weekly/briefing", post({ language: lang })),
    onSuccess: () => void query.refetch(),
  });
  const summary = briefing.data ?? query.data?.digest.briefing;
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">PAYTM KARO · NOTIFICATIONS</span>
          <h1>Weekly updates</h1>
          <p>A simple weekly check-in for upcoming payments and AutoPay renewals.</p>
        </div>
        <button className="primary" onClick={() => seed.mutate()} disabled={seed.isPending}>
          <RefreshCw size={16} /> {seed.isPending ? "Loading…" : "Load demo week"}
        </button>
      </div>
      <div className="simulation-banner"><ShieldCheck size={20} /> Simulation only. These are in-app previews, with no real debits or push notifications.</div>
      <Notice error={query.error ?? seed.error ?? decide.error ?? briefing.error} />
      {query.isPending ? <Loading /> : (
        <section className="panel notification-panel">
          <div className="section-title"><h2><Bell size={20} /> Notification feed</h2></div>
          {query.data?.mandates.length ? query.data.mandates.map((m) => (
            <article className="notification-item" key={m.id}>
              <div className="notification-icon"><CalendarDays size={21} /></div>
              <div className="notification-copy">
                <strong>{renewalName(m)}</strong>
                <p>{money(m.amount_paise)} · {m.frequency.toLowerCase()} · next date {m.next_debit}</p>
                <p>{m.status === "PAUSED" ? "Paused in this simulation." : m.unused_days >= 60 ? `No recent use for ${m.unused_days} days. Review before renewal.` : "Upcoming renewal. Review your AutoPay preference."}</p>
                <div className="notification-actions">
                  <span className="status-pill">{m.status}</span>
                  <button disabled={decide.isPending || m.status === "PAUSED"} onClick={() => decide.mutate({ id: m.id, action: "PAUSE" })}>Pause demo</button>
                  {m.status === "PAUSED" && <button disabled={decide.isPending} onClick={() => decide.mutate({ id: m.id, action: "KEEP" })}>Resume demo</button>}
                </div>
              </div>
            </article>
          )) : <p className="feed-empty">No updates yet. Load a demo week to see example notifications.</p>}
        </section>
      )}
      {Boolean(query.data?.mandates.length) && (
        <section className="panel">
          <h2>Explain my week</h2>
          <p>Generate an optional AI summary from the recorded demo events.</p>
          <div className="notification-actions">
            <select aria-label="Summary language" value={lang} onChange={(e) => { setLang(e.target.value as Lang); briefing.reset(); }}>
              {LANG_OPTIONS.map((o) => <option key={o.code} value={o.code}>{o.label}</option>)}
            </select>
            <button className="primary" disabled={briefing.isPending} onClick={() => briefing.mutate()}>{briefing.isPending ? "Generating…" : "Generate summary"}</button>
          </div>
          {summary && <div className="summary-copy" aria-live="polite">
            <p>{summary.summary}</p><p>{summary.recommendation}</p>
            {summary.findings && <details><summary>Supporting findings</summary>
              {summary.findings.map((f, i) => <p key={i}>{f.text} <small>({f.evidenceIds.join(", ")})</small></p>)}
            </details>}
            {summary.evidence && <details><summary>Evidence records</summary>
              {summary.evidence.map((e) => <div key={e.id}><strong>{e.id} · {e.kind}</strong><pre>{JSON.stringify(e.data, null, 2)}</pre></div>)}
            </details>}
            <button onClick={() => speakText(summary.summary, lang, () => {})}>Read aloud</button>
          </div>}
        </section>
      )}
      {query.data && <details className="panel financial-details">
        <summary>Simulation details</summary>
        <p>Paused renewal value · {money(query.data.digest.saved_paise)}</p>
        <h2>Service suggestions</h2>
        {query.data.digest.pillars.map((p) => <p key={p.pillar}><strong>{p.pillar} · {p.status}</strong><br />{p.detail}</p>)}
        <h2>Recorded alerts</h2>
        {query.data.alerts.length ? query.data.alerts.map((a) => <p key={a.id}><strong>{a.alert_type} · {a.severity}</strong><br />{String(a.payload.summary ?? "Payment event recorded.")}</p>) : <p>No recorded alerts.</p>}
      </details>}
    </>
  );
}
