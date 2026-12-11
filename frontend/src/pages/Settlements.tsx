import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { api } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date, money } from "../utils/format";
import type { Page, Remittance, Settlement } from "../types";

export default function Settlements() {
  const [page, setPage] = useState(0);
  const remittances = useQuery({
    queryKey: ["remittances"],
    queryFn: () => api<Page<Remittance>>("/remittances?limit=100&offset=0"),
    refetchInterval: 5000,
  });
  const settlements = useQuery({
    queryKey: ["settlements", page],
    queryFn: () =>
      api<Page<Settlement>>(`/settlements?limit=10&offset=${page * 10}`),
    refetchInterval: 5000,
  });
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Settlements</h1>
          <p>
            Provider remittances, reserved obligations, and simulated merchant
            payouts.
          </p>
        </div>
      </div>
      <Notice error={remittances.error ?? settlements.error} />
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Provider remittances</h2>
          <span className="small muted">
            {remittances.data?.total ?? "—"} total
          </span>
        </div>
        {remittances.isPending ? (
          <Loading />
        ) : remittances.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Payment</th>
                  <th>Received</th>
                  <th>Merchant funded</th>
                  <th>Status</th>
                </tr>
              </thead>
              <tbody>
                {remittances.data.items.map((r) => (
                  <tr key={r.id}>
                    <td className="reference">
                      {r.paymentId.slice(0, 12)}
                      <br />
                      {date(r.createdAt)}
                    </td>
                    <td>{money(r.amountPaise)}</td>
                    <td>{money(r.fundedPaise)}</td>
                    <td>
                      <Badge value={r.status} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <Empty>No provider remittances have been confirmed.</Empty>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Merchant payouts</h2>
          <a href="/api/v1/settlements/report.csv" className="text-button">
            Download CSV
          </a>
        </div>
        {settlements.isPending ? (
          <Loading />
        ) : settlements.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Reference</th>
                  <th>Amount</th>
                  <th>Status</th>
                  <th>Provider reference</th>
                </tr>
              </thead>
              <tbody>
                {settlements.data.items.map((s) => (
                  <tr key={s.id}>
                    <td>
                      {s.businessReference}
                      <span className="reference">{date(s.createdAt)}</span>
                    </td>
                    <td>{money(s.amountPaise)}</td>
                    <td>
                      <Badge value={s.status} />
                    </td>
                    <td className="reference">
                      {s.providerReference?.slice(0, 12) ?? "—"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <Empty>No merchant payouts yet.</Empty>
        )}
        <div className="pagination">
          <button disabled={!page} onClick={() => setPage((p) => p - 1)}>
            Previous
          </button>
          <span>Page {page + 1}</span>
          <button
            disabled={
              !settlements.data || (page + 1) * 10 >= settlements.data.total
            }
            onClick={() => setPage((p) => p + 1)}
          >
            Next
          </button>
        </div>
      </section>
      <p className="small muted">
        Only financial operations roles can initiate remittance or settlement.
        Payouts are limited by available merchant payable, remitted cash, and
        unallocated funding.
      </p>
    </>
  );
}
