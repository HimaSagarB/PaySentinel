import { Link } from "react-router-dom";
import { ArrowRight, Bell, CreditCard, ShieldCheck } from "lucide-react";
import { useQuery } from "@tanstack/react-query";
import { api } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date, money } from "../utils/format";
import type { Page, Payment } from "../types";

type OverviewData = {
  payments: {
    successful: number;
    failed: number;
    pending: number;
    gross_captured_paise: number;
    total: number;
  };
  refunds: { successful: number; refunded_paise: number; pending: number };
  settlements: { completed: number; pending: number; settled_paise: number };
  availableSettlementPaise: number;
  reconciliation: { open_discrepancies: number; affected_paise: number };
};

export default function Overview() {
  const overview = useQuery({
    queryKey: ["overview"],
    queryFn: () => api<OverviewData>("/overview"),
    refetchInterval: 15_000,
  });
  const recent = useQuery({
    queryKey: ["overview-payments"],
    queryFn: () => api<Page<Payment>>("/payments?limit=5&offset=0"),
  });
  const data = overview.data;
  const resolved = (data?.payments.successful ?? 0) + (data?.payments.failed ?? 0);
  const successRate = resolved
    ? Math.round(((data?.payments.successful ?? 0) / resolved) * 1000) / 10
    : 0;
  const cards = data
    ? [
        ["Captured amount", money(data.payments.gross_captured_paise)],
        ["Successful payments", data.payments.successful],
        ["Pending payments", data.payments.pending],
        ["Success rate", resolved ? `${successRate}%` : "—"],
      ]
    : [];
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Overview</h1>
          <p>Track payment activity and review what needs attention.</p>
        </div>
        <button onClick={() => void overview.refetch()}>Refresh</button>
      </div>
      <section className="welcome-strip">
        <div className="welcome-icon"><ShieldCheck size={26} /></div>
        <div><span className="eyebrow">PAYTM KARO</span><h2>Your payment workspace</h2>
          <p>Follow payments, check outcomes and review weekly updates in one place.</p>
        </div>
      </section>
      <div className="quick-links">
        <Link to="/payments"><CreditCard size={19} /> Payment history <ArrowRight size={15} /></Link>
        <Link to="/shield"><Bell size={19} /> Weekly updates <ArrowRight size={15} /></Link>
      </div>
      <Notice error={overview.error ?? recent.error} />
      {overview.isPending ? (
        <Loading />
      ) : data ? (
        <div className="overview-grid">
          {cards.map(([label, value]) => (
            <div className="overview-card" key={label}>
              <span>{label}</span>
              <strong>{value}</strong>
            </div>
          ))}
        </div>
      ) : null}
      {data && <details className="panel financial-details">
        <summary>More financial details</summary>
        <dl>
          <div><dt>Failed payments</dt><dd>{data.payments.failed}</dd></div>
          <div><dt>Refunded</dt><dd>{money(data.refunds.refunded_paise)}</dd></div>
          <div><dt>Available to settle</dt><dd>{money(data.availableSettlementPaise)}</dd></div>
          <div><dt>Pending settlements</dt><dd>{data.settlements.pending}</dd></div>
          <div><dt>Completed settlements</dt><dd>{data.settlements.completed}</dd></div>
        </dl>
      </details>}
      {data && data.reconciliation.open_discrepancies > 0 && (
        <div className="panel" role="status">
          {data.reconciliation.open_discrepancies} open reconciliation cases ·{" "}
          {money(data.reconciliation.affected_paise)} affected
        </div>
      )}
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Recent payments</h2>
          <Link to="/payments">View all payments →</Link>
        </div>
        {recent.isPending ? (
          <Loading />
        ) : recent.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr><th>Payment</th><th>Amount</th><th>Method</th><th>State</th><th>Created</th></tr>
              </thead>
              <tbody>
                {recent.data.items.map((payment) => (
                  <tr key={payment.id}>
                    <td className="reference">{payment.id.slice(0, 12)}</td>
                    <td>{money(payment.amountPaise)}</td>
                    <td>{payment.method}</td>
                    <td><Badge value={payment.state} /></td>
                    <td>{date(payment.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <Empty>Your first completed checkout will appear here.</Empty>
        )}
      </section>
    </>
  );
}
