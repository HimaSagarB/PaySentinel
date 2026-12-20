import { useEffect, useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { ArrowLeft, ArrowUpRight, AudioLines, Bell, CalendarDays, Coins, Home, LockKeyhole, Plus, Settings, ShieldCheck, Target, Users, Wallet } from "lucide-react";
import { api, post } from "../api/client";
import { Notice } from "../components/Common";
import { LANG_OPTIONS, speakText, stopSpeech, type Lang } from "../utils/i18n";
import {
  breakdown, changes, initialMoneyDemo, insightCopy, loadMoneyDemo, rupees,
  saveMoneyDemo, spendingSurprises, total, type MoneyDemo as DemoData,
} from "../utils/moneyDemo";

type Tab = "home" | "goals" | "family" | "settings";
type Answer = { summary: string; findings: { text: string; evidenceIds: string[] }[]; model: string };
const tabs = [
  { id: "home", label: "Money home", icon: Home },
  { id: "goals", label: "Goals", icon: Target },
  { id: "family", label: "Family circle", icon: Users },
] as const;

export default function MoneyHome({ scope = "public-demo", workspace = false }: { scope?: string; workspace?: boolean }) {
  const key = `paytm-karo:money-demo:v1:${scope}`;
  const [data, setData] = useState<DemoData>(() => loadMoneyDemo(key));
  const [tab, setTab] = useState<Tab>("home");
  const [lang, setLang] = useState<Lang>("en");
  const [goalName, setGoalName] = useState("");
  const [goalTarget, setGoalTarget] = useState("");
  const [contribution, setContribution] = useState<Record<string, string>>({});
  const [budget, setBudget] = useState(String(data.budget));
  const [balance, setBalance] = useState(String(data.balance));
  const [message, setMessage] = useState("");
  const [speaking, setSpeaking] = useState(false);
  const [billName, setBillName] = useState("");
  const [billAmount, setBillAmount] = useState("");
  const [showHistory, setShowHistory] = useState(false);
  const spent = total(data.expenses);
  const delta = spent - data.budget;
  const comparison = changes(data);
  const largest = comparison.find(c => c.change > 0);
  const copy = insightCopy[lang];
  const explanation = delta > 0
    ? copy.budget(rupees(spent), rupees(data.budget), rupees(delta))
    : copy.within(rupees(spent), rupees(data.budget), rupees(-delta));
  const ai = useMutation({
    mutationFn: () => api<Answer>("/money/demo/explain", post({
      consent: true, budget: data.budget, language: lang,
      categories: breakdown(data.expenses).map((r, i) => ({
        category: r.category, current: r.amount, previous: breakdown(data.previous)[i].amount,
      })),
    })),
  });
  useEffect(() => { saveMoneyDemo(key, data); }, [key, data]);
  useEffect(() => () => stopSpeech(), []);
  function update(fn: (d: DemoData) => DemoData) {
    setData(fn);
    ai.reset();
    setMessage("");
  }
  function reset() {
    if (!window.confirm("Reset all local demo goals, bills and settings?")) return;
    update(() => initialMoneyDemo());
    setBudget("10000");
    setBalance("8500");
    setMessage("Demo data reset.");
  }
  function positive(value: string) {
    const n = Number(value);
    return Number.isInteger(n) && n > 0 && n <= 10000000 ? n : 0;
  }
  function speak() {
    if (speaking) { stopSpeech(); setSpeaking(false); return; }
    if (speakText(ai.data?.summary ?? explanation, lang, () => setSpeaking(false))) setSpeaking(true);
    else setMessage("Voice playback is unavailable in this browser.");
  }
  const upcomingTotal = data.upcoming.reduce((sum, bill) => sum + bill.amount, 0);
  const surprises = spendingSurprises(data);
  const categoryRows = breakdown(data.expenses).sort((a, b) => b.amount - a.amount);
  return (
    <div className="money-home">
      {!workspace && <div className="money-top"><Link to="/demo"><ArrowLeft size={16} /> Demo centre</Link><strong>Paytm <b>करो</b></strong></div>}
      <div className="page-heading">
        <div><span className="eyebrow">PAYTM KARO · MONEY TOOLS</span><h1>Your money home</h1>
          <p>Understand your spending, plan goals and share selected household bills.</p></div>
        <div className="money-header-actions">
        <button type="button" aria-label="Privacy settings" aria-pressed={tab === "settings"} onClick={() => { setTab("settings"); setMessage(""); }}><Settings size={18} /></button>
        <select aria-label="Explanation language" value={lang} onChange={e => { stopSpeech(); setSpeaking(false); setLang(e.target.value as Lang); ai.reset(); }}>
          {LANG_OPTIONS.map(l => <option value={l.code} key={l.code}>{l.label}</option>)}
        </select>
        </div>
      </div>
      <div className="simulation-banner"><ShieldCheck size={20} /> Demo data stored on this device. No bank access or real money movement.</div>
      <div className="money-tabs" role="group" aria-label="Money sections">
        {tabs.map(({ id, label, icon: Icon }) => <button key={id} aria-pressed={tab === id} onClick={() => { setTab(id); setMessage(""); }}>
          <Icon size={17} /> {label}
        </button>)}
      </div>
      {message && <p role="status" className="simulation-banner">{message}</p>}
      {tab === "home" && <>
        <div className="money-grid">
          <section className="money-hero"><Wallet size={22} /><span>Tracked this month</span><strong>{rupees(spent)}</strong>
            <p>Demo budget {rupees(data.budget)} · {delta > 0 ? `${rupees(delta)} over` : `${rupees(-delta)} remaining`}</p>
          </section>
          <section className="panel money-card"><Target size={22} /><h2>Goal progress</h2>
            {data.goals.length ? <><strong>{data.goals[0].name}</strong><p>{rupees(data.goals[0].saved)} of {rupees(data.goals[0].target)}</p>
              <progress value={data.goals[0].saved} max={data.goals[0].target} /></> : <p>Create your first goal.</p>}
            <button onClick={() => setTab("goals")}>View goals <ArrowUpRight size={15} /></button>
          </section>
        </div>
        <section className="panel money-card"><h2><CalendarDays size={20} /> Next 7 days</h2>
          <p>Entered demo balance · {rupees(data.balance)}. Expected bills · {rupees(upcomingTotal)}.</p>
          <strong>Estimated balance after these bills · {rupees(data.balance - upcomingTotal)}</strong>
          <p>Projection includes listed bills only. It excludes other income and spending.</p>
          {data.upcoming.map(b => <div className="category-row" key={b.id}><span>{b.name} · {b.date}</span><strong>{rupees(b.amount)}</strong></div>)}
        </section>
        <section className="panel money-card"><h2>Spending by category</h2>
          {categoryRows.map(r => <div className="category-row" key={r.category}><span>{r.category}</span>
            <progress value={r.amount} max={Math.max(1, spent)} /><strong>{rupees(r.amount)}</strong></div>)}
          <button onClick={() => setShowHistory(!showHistory)}>{showHistory ? "Hide" : "View"} transactions</button>
          {showHistory && data.expenses.map(r => <div className="category-row" key={r.id}><span>{r.label} · {r.date}</span><strong>{rupees(r.amount)}</strong></div>)}
        </section>
        <section className="panel money-card"><div className="section-title"><h2><AudioLines size={20} /> Money explained</h2></div>
          {data.privacy.insights ? <>
            <p>{explanation}</p>
            {largest && <p>{copy.increase(largest.category, rupees(largest.change))}</p>}
            {surprises.length > 0 && <details><summary>Changes worth reviewing ({surprises.length})</summary>
              <p>Categories at least ₹500 and 25% above the previous month.</p>
              {surprises.map(r => <p key={r.category}><strong>{r.category}</strong> · {rupees(r.previous)} → {rupees(r.amount)}</p>)}
            </details>}
            <details><summary>See the comparison</summary>
              {comparison.map(r => <div className="category-row" key={r.category}><span>{r.category}</span>
                <span>{rupees(r.previous)} → {rupees(r.amount)}</span></div>)}
            </details>
            <div className="notification-actions">
              <button onClick={speak}><AudioLines size={16} /> {speaking ? "Stop audio" : "Listen"}</button>
              {workspace && data.privacy.externalAi && <button className="primary" disabled={ai.isPending} onClick={() => ai.mutate()}>
                {ai.isPending ? "Generating…" : "Ask AI to explain"}
              </button>}
            </div>
            <Notice error={ai.error} />
            {ai.data && <div className="summary-copy"><small>{ai.data.model} · AI summary</small><p>{ai.data.summary}</p>
              {ai.data.findings.map((f, i) => <p key={i}>{f.text} <small>({f.evidenceIds.join(", ")})</small></p>)}</div>}
          </> : <p>Personalized insights are off. You can enable them in privacy settings.</p>}
        </section>
      </>}
      {tab === "goals" && <section className="panel money-card"><h2><Target size={20} /> Savings goals</h2>
        <p>Track planned savings. Contributions here are simulated.</p>
        {data.goals.map(g => <article className="money-entry" key={g.id}><strong>{g.name}</strong>
          <p>{rupees(g.saved)} of {rupees(g.target)} · {rupees(g.target - g.saved)} left</p>
          <progress value={g.saved} max={g.target} />
          <form className="notification-actions" onSubmit={e => {
            e.preventDefault(); const amount = positive(contribution[g.id] ?? "");
            if (!amount || amount > g.target - g.saved) { setMessage("Enter an amount within the remaining goal."); return; }
            update(d => ({ ...d, goals: d.goals.map(x => x.id === g.id ? { ...x, saved: x.saved + amount } : x) }));
            setContribution(c => ({ ...c, [g.id]: "" })); setMessage("Demo contribution recorded.");
          }}>
            <input type="number" min="1" aria-label={`Contribution to ${g.name}`} value={contribution[g.id] ?? ""} onChange={e => setContribution(c => ({ ...c, [g.id]: e.target.value }))} placeholder="Amount in ₹" />
            <button disabled={g.saved >= g.target}>Add demo savings</button>
          </form>
        </article>)}
        <form className="money-form" onSubmit={e => {
          e.preventDefault(); const target = positive(goalTarget);
          if (!goalName.trim() || !target) { setMessage("Enter a goal name and a positive target."); return; }
          update(d => ({ ...d, goals: [...d.goals, { id: crypto.randomUUID(), name: goalName.trim(), target, saved: 0 }] }));
          setGoalName(""); setGoalTarget(""); setMessage("Goal created.");
        }}>
          <label>Goal name<input required maxLength={60} value={goalName} onChange={e => setGoalName(e.target.value)} placeholder="e.g. Emergency fund" /></label>
          <label>Target in ₹<input required type="number" min="1" max="10000000" value={goalTarget} onChange={e => setGoalTarget(e.target.value)} /></label>
          <button className="primary"><Plus size={16} /> Create goal</button>
        </form>
      </section>}
      {tab === "family" && <section className="panel money-card"><h2><Users size={20} /> Family circle</h2>
        <p>Share only selected demo bills. Personal transactions and goals stay private.</p>
        {!data.privacy.insights && <p>Family sharing is controlled independently in privacy settings.</p>}
        {!data.family.enabled ? <button className="primary" onClick={() => update(d => ({ ...d, family: { ...d.family, enabled: true } }))}>Enable demo circle</button> : <>
          {!data.family.invited ? <button onClick={() => update(d => ({ ...d, family: { ...d.family, invited: true } }))}>Invite demo member</button>
            : !data.family.accepted ? <button onClick={() => update(d => ({ ...d, family: { ...d.family, accepted: true } }))}>Simulate member accepting invitation</button>
              : <p className="status-pill">Demo member accepted</p>}
          {data.family.bills.map(b => <article className="money-entry" key={b.id}><strong>{b.name} · {rupees(b.amount)}</strong>
            <p>{b.shared ? "Visible to demo member" : "Private"} · {b.settled ? "Marked settled" : "Open"}</p>
            <div className="notification-actions">
              <button disabled={!data.family.accepted} onClick={() => update(d => ({ ...d, family: { ...d.family, bills: d.family.bills.map(x => x.id === b.id ? { ...x, shared: !x.shared } : x) } }))}>{b.shared ? "Stop sharing" : "Share bill"}</button>
              {b.shared && <button onClick={() => update(d => ({ ...d, family: { ...d.family, bills: d.family.bills.map(x => x.id === b.id ? { ...x, settled: !x.settled } : x) } }))}>{b.settled ? "Reopen" : "Mark settled"}</button>}
            </div>
          </article>)}
          <form className="money-form" onSubmit={e => {
            e.preventDefault(); const amount = positive(billAmount);
            if (!billName.trim() || !amount) { setMessage("Enter a bill name and amount."); return; }
            update(d => ({ ...d, family: { ...d.family, bills: [...d.family.bills, { id: crypto.randomUUID(), name: billName.trim(), amount, shared: false, settled: false }] } }));
            setBillName(""); setBillAmount(""); setMessage("Private demo bill added.");
          }}>
            <label>Bill name<input required maxLength={60} value={billName} onChange={e => setBillName(e.target.value)} /></label>
            <label>Amount in ₹<input required type="number" min="1" max="10000000" value={billAmount} onChange={e => setBillAmount(e.target.value)} /></label>
            <button><Plus size={16} /> Add demo bill</button>
          </form>
          <button onClick={() => update(d => ({ ...d, family: { ...d.family, enabled: false, invited: false, accepted: false, bills: d.family.bills.map(b => ({ ...b, shared: false })) } }))}>Disable circle and revoke sharing</button>
        </>}
        {data.family.enabled && data.family.accepted && <details><summary>Preview member view</summary>
          {data.family.bills.some(b => b.shared) ? data.family.bills.filter(b => b.shared).map(b => <p key={b.id}>{b.name} · {rupees(b.amount)} · {b.settled ? "Settled" : "Open"}</p>) : <p>No bills shared.</p>}
        </details>}
      </section>}
      {tab === "settings" && <section className="panel money-card"><h2><LockKeyhole size={20} /> Privacy settings</h2>
        <p>These controls apply to this local demo. No bank data is connected.</p>
        <label className="setting-row"><input type="checkbox" checked={data.privacy.insights} onChange={e => update(d => ({ ...d, privacy: { ...d.privacy, insights: e.target.checked, externalAi: e.target.checked ? d.privacy.externalAi : false } }))} />
          Enable spending insights</label>
        <label className="setting-row"><input type="checkbox" disabled={!data.privacy.insights} checked={data.privacy.externalAi}
          onChange={e => update(d => ({ ...d, privacy: { ...d.privacy, externalAi: e.target.checked } }))} />
          Allow optional external AI summaries of category totals and budget</label>
        <p>AI sharing is off by default. Names, goals and family bills are excluded from AI requests. AI summaries require a signed-in workspace and configured provider.</p>
        <label className="money-form">Monthly budget in ₹<input type="number" min="1" max="10000000" value={budget} onChange={e => setBudget(e.target.value)} /></label>
        <button onClick={() => { const n = positive(budget); if (!n) { setMessage("Enter a valid positive budget."); return; }
          update(d => ({ ...d, budget: n })); setMessage("Budget updated."); }}>Save budget</button>
        <label className="money-form">Demo available balance in ₹<input type="number" min="0" max="10000000" value={balance} onChange={e => setBalance(e.target.value)} /></label>
        <button onClick={() => { const n = Number(balance); if (!balance || !Number.isInteger(n) || n < 0 || n > 10000000) { setMessage("Enter a valid balance."); return; }
          update(d => ({ ...d, balance: n })); setMessage("Demo balance updated."); }}>Save balance</button>
        <button onClick={reset}>Reset local demo</button>
      </section>}
      <p className="money-foot"><Bell size={15} /> Demo insights use sample transactions. <Coins size={15} /> Goals and shared bills are local simulations.</p>
    </div>
  );
}
