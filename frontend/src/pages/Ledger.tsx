import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { api } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date, exactMoney } from "../utils/format";
import type {
  LedgerBalance,
  LedgerDetail,
  LedgerInvariants,
  LedgerJournal,
  Page,
} from "../types";

const labels: Record<string, string> = {
  PROVIDER_RECEIVABLE: "Provider receivable",
  MERCHANT_PAYABLE: "Merchant payable",
  PLATFORM_FEE_REVENUE: "Platform fee revenue",
  PLATFORM_SETTLEMENT_CASH: "Platform settlement cash",
  REFUND_CLEARING: "Refund clearing",
  MERCHANT_SETTLEMENT_CLEARING: "Settlement clearing",
  MERCHANT_RECEIVABLE: "Merchant receivable",
  journalBalance: "Balanced posted journals",
  captureBundle: "Capture and outbox bundle",
  captureAllocation: "Exact gross, net and fee allocation",
  projections: "Stored balance projections",
  providerDebit: "Independent provider debit",
  refundsAndSettlement: "Refunds and settlement",
};

export default function Ledger() {
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<string>();
  const balances = useQuery({
    queryKey: ["ledger-balances"],
    queryFn: () => api<LedgerBalance[]>("/ledger/balances"),
    refetchInterval: 5000,
  });
  const journals = useQuery({
    queryKey: ["ledger-journals", page],
    queryFn: () =>
      api<Page<LedgerJournal>>(`/ledger/journals?limit=10&offset=${page * 10}`),
    refetchInterval: 5000,
  });
  const detail = useQuery({
    queryKey: ["ledger-journal", selected],
    queryFn: () => api<LedgerDetail>(`/ledger/journals/${selected}`),
    enabled: !!selected,
  });
  const invariants = useQuery({
    queryKey: ["ledger-invariants"],
    queryFn: () => api<LedgerInvariants>("/ledger/invariants"),
    refetchInterval: 5000,
  });
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Ledger</h1>
          <p>Posted double-entry captures and their exact integer balances.</p>
        </div>
      </div>
      <Notice
        error={
          balances.error ?? journals.error ?? invariants.error ?? detail.error
        }
      />
      <section className="panel">
        <div className="section-title">
          <h2>Account balances</h2>
          <span className="small muted">INR · paise-backed</span>
        </div>
        {balances.isPending ? (
          <Loading />
        ) : balances.data?.length ? (
          <div className="ledger-grid">
            {balances.data.map((b) => (
              <div className="ledger-stat" key={b.accountId}>
                <span className="small muted">{labels[b.code] ?? b.code}</span>
                <strong>{exactMoney(b.balancePaise)}</strong>
                <small>
                  Debits {exactMoney(b.debitPaise)} · Credits{" "}
                  {exactMoney(b.creditPaise)}
                </small>
              </div>
            ))}
          </div>
        ) : (
          <Empty>No current-book capture has posted for this merchant.</Empty>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Posted journals</h2>
          <span className="small muted">
            {journals.data?.total ?? "—"} total
          </span>
        </div>
        {journals.isPending ? (
          <Loading />
        ) : journals.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Journal</th>
                  <th>Source</th>
                  <th>Debits</th>
                  <th>Credits</th>
                  <th>State</th>
                </tr>
              </thead>
              <tbody>
                {journals.data.items.map((j) => (
                  <tr key={j.id}>
                    <td>
                      <button
                        className="text-button"
                        onClick={() => setSelected(j.id)}
                      >
                        {j.id.slice(0, 12)}
                      </button>
                      <span className="reference">{date(j.postedAt)}</span>
                    </td>
                    <td className="reference">
                      {j.sourceType.replaceAll("_", " ")} ·{" "}
                      {j.sourceId.slice(0, 8)}
                    </td>
                    <td>{exactMoney(j.debitPaise)}</td>
                    <td>{exactMoney(j.creditPaise)}</td>
                    <td>
                      <Badge value={j.status} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          !journals.isError && <Empty>No posted financial journals yet.</Empty>
        )}
        <div className="pagination">
          <button disabled={!page} onClick={() => setPage((p) => p - 1)}>
            Previous
          </button>
          <span>Page {page + 1}</span>
          <button
            disabled={!journals.data || (page + 1) * 10 >= journals.data.total}
            onClick={() => setPage((p) => p + 1)}
          >
            Next
          </button>
        </div>
      </section>
      {selected && (
        <section className="panel">
          <div className="section-title">
            <h2>Journal entries</h2>
            <button onClick={() => setSelected(undefined)}>Close</button>
          </div>
          <p className="reference">{selected}</p>
          {detail.isPending ? (
            <Loading />
          ) : (
            detail.data && (
              <div className="table-scroll">
                <table>
                  <thead>
                    <tr>
                      <th>Account</th>
                      <th>Direction</th>
                      <th>Amount</th>
                    </tr>
                  </thead>
                  <tbody>
                    {detail.data.entries.map((e) => (
                      <tr key={e.id}>
                        <td>{labels[e.accountCode] ?? e.accountCode}</td>
                        <td>{e.direction}</td>
                        <td>{exactMoney(e.amountPaise)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )
          )}
        </section>
      )}
      <section className="panel">
        <div className="section-title">
          <h2>Financial checks</h2>
          <span className="small muted">Read-only database scan</span>
        </div>
        {invariants.isPending ? (
          <Loading />
        ) : (
          invariants.data && (
            <>
              <div className="invariant-list">
                {Object.entries(invariants.data.checks).map(([name, check]) => (
                  <div className="invariant-row" key={name}>
                    <span>
                      {labels[name] ?? name}
                      <small>
                        {check.checked} checked
                        {check.detail ? ` · ${check.detail}` : ""}
                        {check.failures.length
                          ? ` · ${check.failures.join(", ")}`
                          : ""}
                      </small>
                    </span>
                    <Badge value={check.status} />
                  </div>
                ))}
              </div>
              {invariants.data.legacyCapturedExcluded > 0 && (
                <p className="notice">
                  {invariants.data.legacyCapturedExcluded} Phase 1 capture(s)
                  predate the ledger and are explicitly excluded from the
                  current book.
                </p>
              )}
            </>
          )
        )}
      </section>
      <p className="small muted">
        Provider debit evidence requires the separate read-only checker while
        writes are paused. Refund and settlement checks begin in Phase 3.
      </p>
    </>
  );
}
