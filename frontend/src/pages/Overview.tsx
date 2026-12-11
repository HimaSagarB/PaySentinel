import { Link } from "react-router-dom";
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
        ["Gross captured", money(data.payments.gross_captured_paise)],
        ["Successful payments", data.payments.successful],
        ["Failed payments", data.payments.failed],
        ["Pending / unknown", data.payments.pending],
        ["Success rate", `${successRate}%`],
        ["Refunded", money(data.refunds.refunded_paise)],
        ["Available to settle", money(data.availableSettlementPaise)],
        ["Pending settlements", data.settlements.pending],
        ["Completed settlements", data.settlements.completed],
      ]
    : [];
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">LIVE MERCHANT DATA</span>
          <h1>Overview</h1>
          <p>Balances and outcomes from your payments and ledger.</p>
        </div>
        <button onClick={() => void overview.refetch()}>Refresh</button>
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
