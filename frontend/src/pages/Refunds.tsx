import { useRef, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date, money } from "../utils/format";
import type { Page, Payment, Refund } from "../types";

function toPaise(value: string): number {
  if (!/^\d{1,9}(\.\d{1,2})?$/.test(value))
    throw new Error(
      "Enter a valid INR amount with at most two decimal places.",
    );
  const [rupees, fraction = ""] = value.split(".");
  return Number(rupees) * 100 + Number(fraction.padEnd(2, "0"));
}

export default function Refunds() {
  const cache = useQueryClient();
  const [paymentId, setPaymentId] = useState("");
  const [amount, setAmount] = useState("");
  const [scenario, setScenario] = useState("success");
  const [error, setError] = useState<Error>();
  const reservation = useRef<{ content: string; key: string } | undefined>(
    undefined,
  );
  const [page, setPage] = useState(0);
  const payments = useQuery({
    queryKey: ["captured-payments"],
    queryFn: () => api<Page<Payment>>("/payments?limit=100&offset=0"),
  });
  const refunds = useQuery({
    queryKey: ["refunds", page],
    queryFn: () => api<Page<Refund>>(`/refunds?limit=10&offset=${page * 10}`),
    refetchInterval: 5000,
  });
  const create = useMutation({
    mutationFn: (input: {
      paymentId: string;
      amountPaise: number;
      scenario: string;
      key: string;
    }) =>
      api<Refund>(`/payments/${input.paymentId}/refunds`, {
        ...post({ amountPaise: input.amountPaise, scenario: input.scenario }),
        headers: { "Idempotency-Key": input.key },
      }),
    onSuccess: () => {
      void cache.invalidateQueries({ queryKey: ["refunds"] });
      void cache.invalidateQueries({ queryKey: ["ledger"] });
    },
  });
  const recheck = useMutation({
    mutationFn: (id: string) => api<Refund>(`/refunds/${id}/recheck`, post()),
    onSuccess: () => void cache.invalidateQueries({ queryKey: ["refunds"] }),
  });
  const submit = () => {
    try {
      const amountPaise = toPaise(amount);
      if (amountPaise <= 0) throw new Error("Refund amount must be positive.");
      if (!paymentId) throw new Error("Select a captured payment.");
      setError(undefined);
      const content = `${paymentId}:${amountPaise}:${scenario}`;
      if (
        reservation.current?.content !== content ||
        create.data?.status === "SUCCEEDED" ||
        create.data?.status === "FAILED"
      )
        reservation.current = { content, key: crypto.randomUUID() };
      create.mutate({
        paymentId,
        amountPaise,
        scenario,
        key: reservation.current.key,
      });
    } catch (cause) {
      setError(cause as Error);
    }
  };
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Refunds</h1>
          <p>
            Reserve a partial or full synthetic refund against a captured
            payment.
          </p>
        </div>
      </div>
      <Notice error={error ?? create.error ?? recheck.error ?? refunds.error} />
      <section className="panel">
        <div className="section-title">
          <h2>Request a refund</h2>
        </div>
        <div className="financial-form">
          <label>
            Captured payment
            <select
              value={paymentId}
              onChange={(e) => setPaymentId(e.target.value)}
            >
              <option value="">Choose a payment</option>
              {payments.data?.items
                .filter(
                  (p) => p.state === "CAPTURED" && p.accountingVersion === 1,
                )
                .map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.id.slice(0, 12)} · {money(p.amountPaise)}
                  </option>
                ))}
            </select>
          </label>
          <label>
            Refund amount (INR)
            <input
              inputMode="decimal"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              placeholder="200.00"
            />
          </label>
          <label>
            Provider outcome
            <select
              value={scenario}
              onChange={(e) => setScenario(e.target.value)}
            >
              <option value="success">Successful refund</option>
              <option value="decline">Definitive failure</option>
              <option value="lost_response">Confirmation lost</option>
            </select>
          </label>
          <button
            className="primary"
            disabled={create.isPending}
            onClick={submit}
          >
            {create.isPending ? "Requesting…" : "Request synthetic refund"}
          </button>
        </div>
        <p className="small muted">
          The non-refundable processing fee remains earned. A refund requires
          available merchant payable and, after remittance, unallocated cash. An
          unresolved refund keeps its reservation.
        </p>
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Refund history</h2>
          <span className="small muted">
            {refunds.data?.total ?? "—"} total
          </span>
        </div>
        {refunds.isPending ? (
          <Loading />
        ) : refunds.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Refund</th>
                  <th>Payment</th>
                  <th>Amount</th>
                  <th>Funding</th>
                  <th>Status</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {refunds.data.items.map((r) => (
                  <tr key={r.id}>
                    <td>
                      <span className="reference">
                        {r.id.slice(0, 12)}
                        <br />
                        {date(r.createdAt)}
                      </span>
                    </td>
                    <td className="reference">{r.paymentId.slice(0, 12)}</td>
                    <td>{money(r.amountPaise)}</td>
                    <td>{r.fundingStage}</td>
                    <td>
                      <Badge value={r.status} />
                    </td>
                    <td>
                      {["PROCESSING", "UNKNOWN"].includes(r.status) && (
                        <button
                          disabled={recheck.isPending}
                          onClick={() => recheck.mutate(r.id)}
                        >
                          Recheck provider
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <Empty>No refunds yet.</Empty>
        )}
        <div className="pagination">
          <button disabled={!page} onClick={() => setPage((p) => p - 1)}>
            Previous
          </button>
          <span>Page {page + 1}</span>
          <button
            disabled={!refunds.data || (page + 1) * 10 >= refunds.data.total}
            onClick={() => setPage((p) => p + 1)}
          >
            Next
          </button>
        </div>
      </section>
    </>
  );
}
