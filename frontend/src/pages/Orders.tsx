import { date, money } from "../utils/format";
import { useRef, useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowUpRight, Plus } from "lucide-react";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import type { CheckoutSession, Order, Page } from "../types";

function parsePaise(value: string) {
  const [rupees, fraction = ""] = value.split(".");
  return Number(BigInt(rupees) * 100n + BigInt(fraction.padEnd(2, "0")));
}
const schema = z.object({
  reference: z.string().trim().min(1).max(128),
  amount: z
    .string()
    .max(16)
    .regex(
      /^\d+(\.\d{1,2})?$/,
      "Enter an amount with at most two decimal places.",
    )
    .refine((v) => {
      try {
        const n = parsePaise(v);
        return n > 0 && n <= 100_000_000_000;
      } catch {
        return false;
      }
    }, "Amount is outside the supported range."),
  description: z.string().max(500),
});
type Fields = z.infer<typeof schema>;
export default function Orders() {
  const [creating, setCreating] = useState(false);
  const [page, setPage] = useState(0);
  const cache = useQueryClient();
  const form = useForm<Fields>({
    resolver: zodResolver(schema),
    defaultValues: { reference: "", amount: "", description: "" },
  });
  const reservation = useRef({ content: "", key: "" });
  const orders = useQuery({
    queryKey: ["orders", page],
    queryFn: () => api<Page<Order>>(`/orders?limit=10&offset=${page * 10}`),
    refetchInterval: 5000,
  });
  const create = useMutation({
    mutationFn: (fields: Fields) => {
      const request = {
        merchantReference: fields.reference,
        amountPaise: parsePaise(fields.amount),
        currency: "INR",
        description: fields.description,
        metadata: {},
        expiresInSeconds: 3600,
      };
      const content = JSON.stringify(request);
      if (reservation.current.content !== content)
        reservation.current = { content, key: crypto.randomUUID() };
      return api<Order>("/orders", {
        ...post(request),
        headers: { "Idempotency-Key": reservation.current.key },
      });
    },
    onSuccess: () => {
      void cache.invalidateQueries({ queryKey: ["orders"] });
      setCreating(false);
      form.reset();
      reservation.current = { content: "", key: "" };
    },
  });
  const checkout = useMutation({
    mutationFn: (id: string) =>
      api<CheckoutSession>(`/orders/${id}/checkout-sessions`, post()),
  });
  const cancel = useMutation({
    mutationFn: (id: string) => api<Order>(`/orders/${id}/cancel`, post()),
    onSuccess: () => void cache.invalidateQueries({ queryKey: ["orders"] }),
  });
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Orders</h1>
          <p>Create a payment request. Share its scoped checkout link.</p>
        </div>
        <button className="primary" onClick={() => setCreating(!creating)}>
          <Plus size={16} />
          {creating ? "Close form" : "Create order"}
        </button>
      </div>
      {creating && (
        <section className="panel">
          <h2>New payment order</h2>
          <form
            className="order-form"
            onSubmit={form.handleSubmit((v) => create.mutate(v))}
          >
            <label>
              Merchant reference
              <input
                {...form.register("reference")}
                placeholder="INV-2026-001"
                maxLength={128}
                required
              />
            </label>
            <label>
              Amount (INR)
              <input
                inputMode="decimal"
                {...form.register("amount")}
                placeholder="1000.00"
                required
              />
            </label>
            <label className="wide">
              Description
              <input
                {...form.register("description")}
                placeholder="Synthetic purchase"
                maxLength={500}
              />
            </label>
            {Object.entries(form.formState.errors).map(([key, e]) => (
              <p className="field-error wide" key={key}>
                {e.message}
              </p>
            ))}
            <Notice error={create.error} />
            <button className="primary" disabled={create.isPending}>
              {create.isPending ? "Creating…" : "Create order"}
            </button>
          </form>
          <p className="small muted">
            INR only · expires in one hour · request retries reuse the same
            idempotency key
          </p>
        </section>
      )}
      <Notice error={orders.error ?? checkout.error ?? cancel.error} />
      {checkout.data && (
        <div className="notice">
          <div>
            <strong>Checkout link ready</strong>
            <p>
              Valid until {date(checkout.data.expiresAt)}. Anyone with this link
              can view and pay this synthetic order.
            </p>
          </div>
          <a className="primary" href={checkout.data.checkoutUrl}>
            Open hosted checkout
            <ArrowUpRight size={16} />
          </a>
        </div>
      )}
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Payment orders</h2>
          <span className="muted small">{orders.data?.total ?? "—"} total</span>
        </div>
        {orders.isPending ? (
          <Loading />
        ) : orders.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Reference</th>
                  <th>Amount</th>
                  <th>Status</th>
                  <th>Created</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {orders.data.items.map((order) => (
                  <tr key={order.id}>
                    <td>
                      <strong>{order.merchantReference}</strong>
                      <span className="reference">{order.id.slice(0, 8)}</span>
                    </td>
                    <td>{money(order.amountPaise)}</td>
                    <td>
                      <Badge
                        value={
                          order.status === "CREATED" &&
                          new Date(order.expiresAt) < new Date()
                            ? "EXPIRED"
                            : order.status
                        }
                      />
                    </td>
                    <td className="small muted">{date(order.createdAt)}</td>
                    <td>
                      <div className="row-actions">
                        {["CREATED", "PAYMENT_PENDING"].includes(
                          order.status,
                        ) &&
                          new Date(order.expiresAt) > new Date() && (
                            <button
                              disabled={checkout.isPending}
                              onClick={() => checkout.mutate(order.id)}
                            >
                              Checkout
                            </button>
                          )}
                        {order.status === "CREATED" && (
                          <button
                            disabled={cancel.isPending}
                            onClick={() => cancel.mutate(order.id)}
                          >
                            Cancel
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          !orders.isError && (
            <Empty>
              No orders yet. Create your first synthetic payment request.
            </Empty>
          )
        )}
        <div className="pagination">
          <button disabled={page === 0} onClick={() => setPage((p) => p - 1)}>
            Previous
          </button>
          <span>Page {page + 1}</span>
          <button
            disabled={!orders.data || (page + 1) * 10 >= orders.data.total}
            onClick={() => setPage((p) => p + 1)}
          >
            Next
          </button>
        </div>
      </section>
      <p className="small muted">
        Amounts are stored as integer paise. Cancelled, expired and paid orders
        cannot start a new payment.
      </p>
    </>
  );
}
