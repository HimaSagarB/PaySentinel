import { useState } from "react";
import { rank, compare, anomaly, fresh, simulate } from "../engine";
import "./intelligence.css";
const rupees = (n: number) => "₹" + n.toLocaleString("en-IN");
const names = ["Recovery", "Policy comparison", "Network review"];
const merchants = [
  "Lotus Pharmacy",
  "Mango Market",
  "Urban Audio",
  "Coast Books",
];
const profiles = [
  [1.05, 0.04, 0.51],
  [4.2, 0.42, 0.94],
  [3.2, 0.37, 0.88],
  [0.92, 0.02, 0.41],
];
const edges = [
  [0, 0],
  [1, 1],
  [2, 1],
  [3, 2],
  [2, 3],
  [1, 3],
];
const targets = ["Bank • 18", "Bank • 72", "Bank • 35", "Device • 04"];
function Network() {
  const [selected, select] = useState(1),
    [zoom, setZoom] = useState(1);
  const [reviews, review] = useState<Record<number, string>>({});
  const [reason, setReason] = useState("");
  const [shared, setShared] = useState(false);
  const links = merchants.map(
    (_, i) =>
      edges.filter(
        ([a, b]) => a === i && edges.some(([c, d]) => c !== i && b === d),
      ).length,
  );
  const scores = profiles.map((p, i) => anomaly([...p, links[i]]));
  const p = profiles[selected];
  return (
    <div className="split">
      <section>
        <small>SHARED IDENTIFIERS · FICTIONAL NETWORK</small>
        <h2>Follow the connections</h2>
        <label>
          <input
            type="checkbox"
            checked={shared}
            onChange={() => setShared(!shared)}
          />{" "}
          Shared only
        </label>
        <label>
          Zoom{" "}
          <input
            type="range"
            min="1"
            max="1.6"
            step=".1"
            value={zoom}
            onChange={(e) => setZoom(+e.target.value)}
          />
        </label>
        <div style={{ overflow: "auto" }}>
          <svg
            viewBox="0 0 520 300"
            style={{ width: zoom * 100 + "%", minWidth: 380 }}
          >
            {edges.map(([a, b]) =>
              shared && !links[a] ? null : (
                <path
                  key={a + "-" + b}
                  d={`M177 ${40 + a * 72} C270 ${40 + a * 72} 250 ${40 + b * 72} 343 ${40 + b * 72}`}
                  stroke={selected === a ? "#0284c7" : "#bbcddd"}
                  strokeWidth={selected === a ? 4 : 2}
                  fill="none"
                />
              ),
            )}
            {[merchants, targets].map((list, k) =>
              list.map((name, i) =>
                shared &&
                !(k
                  ? edges.filter(([, b]) => b === i).length > 1
                  : links[i]) ? null : (
                  <g
                    key={name}
                    transform={`translate(${k * 340 + 3} ${20 + i * 72})`}
                    style={{ cursor: k ? "default" : "pointer" }}
                    onClick={() => {
                      if (!k) {
                        select(i);
                        setReason("");
                      }
                    }}
                  >
                    <rect
                      width="174"
                      height="40"
                      rx="10"
                      fill={
                        !k && selected === i
                          ? "#073968"
                          : k &&
                              edges.some(([a, b]) => a === selected && b === i)
                            ? "#ffe1ac"
                            : "#e9f2fa"
                      }
                    />
                    <text
                      x="87"
                      y="25"
                      textAnchor="middle"
                      fontSize="14"
                      fill={!k && selected === i ? "white" : "#113458"}
                    >
                      {name}
                    </text>
                  </g>
                ),
              ),
            )}
          </svg>
        </div>
        <p>
          Links are evidence for review. Shared devices can also have legitimate
          explanations.
        </p>
      </section>
      <section>
        <small>ISOLATION FOREST · PRIORITY ORDER</small>
        {scores
          .map((score, i) => ({ score, i }))
          .sort((a, b) => b.score - a.score)
          .map(({ score, i }) => (
            <button
              className="row"
              key={i}
              aria-pressed={i === selected}
              onClick={() => {
                select(i);
                setReason("");
              }}
            >
              {merchants[i]} <b>{score.toFixed(3)}</b>
            </button>
          ))}
        <h2>{merchants[selected]}</h2>
        <p>
          {p[0]}× normal volume · {Math.round(p[1] * 100)}% refunds ·{" "}
          {Math.round(p[2] * 100)}% payout ratio · {links[selected]} shared
          identifiers
        </p>
        {reviews[selected] ? (
          <p role="status">{reviews[selected]}</p>
        ) : scores[selected] >= 0.58 ? (
          <>
            <label>
              Analyst note
              <input
                type="text"
                placeholder="Explain the evidence"
                value={reason}
                onChange={(e) => setReason(e.target.value)}
              />
            </label>
            {["Escalate", "Dismiss"].map((a) => (
              <button
                key={a}
                disabled={reason.trim().length < 5}
                onClick={() =>
                  review({ ...reviews, [selected]: a + " · " + reason })
                }
              >
                {a}
              </button>
            ))}
          </>
        ) : (
          <p>Below review threshold of 0.58.</p>
        )}
        <p>Practice queue only. No account action.</p>
      </section>
    </div>
  );
}
function Comparison() {
  const [seed, setSeed] = useState(6115);
  const [result, run] = useState<ReturnType<typeof compare>>();
  return (
    <div className="split">
      <section>
        <small>PAIRED TRIAL · 1,000 FAILURES</small>
        <h2>Does ranking help?</h2>
        <p>
          Both policies see the same synthetic checkouts and sampled outcomes.
          Each outcome depends on method health, amount and attempt count.
        </p>
        <label>
          Experiment seed
          <input
            type="number"
            value={seed}
            onChange={(e) => {
              setSeed(+e.target.value);
              run(undefined);
            }}
          />
        </label>
        <button className="primary" onClick={() => run(compare(seed))}>
          Run comparison
        </button>
        <p>
          The baseline always retries. AI ranks retry, switch and organic
          return, stopping prompts after four failures. This is a simulation of
          assumed behaviour, not a live uplift estimate.
        </p>
      </section>
      <section>
        <small>COMPLETED CHECKOUTS</small>
        {result ? (
          <>
            <h2>
              {((result[1].count - result[0].count) / 10).toFixed(1)} percentage
              points
            </h2>
            {result.map((r, i) => (
              <div key={i}>
                <h3>
                  {i ? "AI policy" : "Always retry"} · {r.count}/1,000
                </h3>
                <progress value={r.count} max={1000} />
                <p>{rupees(r.value)} completed value</p>
              </div>
            ))}
          </>
        ) : (
          <h2>Ready to compare</h2>
        )}
      </section>
    </div>
  );
}
function Recovery() {
  const [entry, setEntry] = useState(fresh),
    [health, setHealth] = useState(45),
    [offline, setOffline] = useState(false),
    [amount, setAmount] = useState(2499);
  const scores = rank([health / 100, amount, Math.max(1, entry.attempts), 1]);
  return (
    <div className="split">
      <section>
        <small>CHECKOUT SIMULATOR · UPI</small>
        <h2>
          {rupees(amount)} · {entry.state}
        </h2>
        <label>
          Purchase amount
          <input
            type="range"
            disabled={entry.state !== "Ready"}
            value={amount}
            min="50"
            max="15000"
            onChange={(e) => setAmount(+e.target.value)}
          />
        </label>
        <label>
          Recent method completion · {health}%
          <input
            type="range"
            min="20"
            max="100"
            value={health}
            onChange={(e) => setHealth(+e.target.value)}
          />
        </label>
        <label>
          <input
            type="checkbox"
            checked={offline}
            onChange={() => setOffline(!offline)}
          />{" "}
          Simulate model outage
        </label>
        {["Decline", "Timeout", "Capture", "Verify"].map((a) => (
          <button
            className={a === "Capture" ? "primary" : ""}
            key={a}
            disabled={a === "Verify" && entry.state !== "Unknown"}
            onClick={() => setEntry(simulate(entry, a, amount))}
          >
            {a}
          </button>
        ))}
        <p>
          Debit {rupees(entry.debits)} · Credit {rupees(entry.credits)} ·
          Attempts {entry.attempts}
        </p>
        {entry.events.map((e, i) => (
          <div key={i} className="event">
            {e}
          </div>
        ))}
      </section>
      <section>
        <small>DECISION TRACE · PS-1</small>
        {entry.state === "Failed" ? (
          offline ? (
            <h2>Manual fallback · model offline</h2>
          ) : (
            <>
              <h2>
                {entry.attempts >= 4
                  ? "Stop prompting"
                  : ["Wait and retry", "Switch to card", "Stop prompting"][
                      scores.indexOf(Math.max(...scores))
                    ]}
              </h2>
              {scores.map((s, i) => (
                <div key={i}>
                  <p>
                    {["Delayed retry", "Switch method", "Organic return"][i]} ·{" "}
                    {Math.round(s * 100)}%
                  </p>
                  <progress max="1" value={s} />
                </div>
              ))}
              <p>
                Model estimates on simulated data. Move the health slider to
                inspect how the ranking changes.
              </p>
            </>
          )
        ) : (
          <>
            <h2>
              {entry.state === "Unknown"
                ? "Retry blocked"
                : entry.state === "Captured"
                  ? "One capture confirmed"
                  : "Choose a provider outcome"}
            </h2>
            <p>
              {entry.state === "Unknown"
                ? "Use Verify to reconcile the original payment. A new capture is blocked."
                : entry.state === "Captured"
                  ? "Try Capture again to exercise the duplicate guard."
                  : "Start with Decline to see the model rank options. Use Timeout to test an uncertain payment."}
            </p>
          </>
        )}
      </section>
    </div>
  );
}
export default function Demo() {
  const [tab, setTab] = useState(0),
    [reset, setReset] = useState(0);
  return (
    <div className="studio">
      <div className="studio-body">
        <div className="topline">
          <strong>
            Paytm <b>करो</b>
          </strong>
          {location.protocol === "file:" ? (
            <small>OFFLINE EDITION</small>
          ) : (
            <a href="/">Merchant workspace ↗</a>
          )}
        </div>
        <header>
          <small>PAYTMKARO / INTERACTIVE LAB</small>
          <h1>
            Keep the sale.
            <br />
            Protect the payment.
          </h1>
          <p>Local simulation · synthetic data · no money movement</p>
        </header>
        {location.protocol !== "file:" && <p><a href="/money-demo">Explore Money Home, goals and family sharing →</a></p>}
        <div className="switcher">
          {names.map((name, i) => (
            <button
              key={name}
              aria-pressed={tab === i}
              onClick={() => setTab(i)}
            >
              {name}
            </button>
          ))}
          <button onClick={() => setReset(reset + 1)}>Reset</button>
        </div>
        <div key={reset}>
          {tab === 0 ? <Recovery /> : tab === 1 ? <Comparison /> : <Network />}
        </div>
        <p>
          Practice sessions reset when you change tabs. For persisted orders,
          ledger entries and authorised reviews, use the merchant workspace.
        </p>
      </div>
    </div>
  );
}
