import { Advisor } from "./Intelligence";
import { money } from "../utils/format";
import { useRef, useState } from "react";
import { ConnectionCheck } from "../components/ConnectionCheck";
import { PaymentTimeline } from "../components/PaymentTimeline";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import {
  CheckCircle2,
  CreditCard,
  ShieldCheck,
  Smartphone,
} from "lucide-react";
import { api, post } from "../api/client";
import { Badge, Loading, Notice } from "../components/Common";
import { CHECKOUT_COPY, LANG_OPTIONS, stopSpeech, type Lang } from "../utils/i18n";
import type { Checkout as CheckoutData, Payment } from "../types";

export default function Checkout() {
  const [token] = useState(
    () => new URLSearchParams(window.location.hash.slice(1)).get("token") ?? "",
  );
  const [method, setMethod] = useState("UPI");
  const [offline, setOffline] = useState(false);
  const [scenario, setScenario] = useState("success");
  const [lang, setLang] = useState<Lang>("en");
  const copy = CHECKOUT_COPY[lang];
  const reservation = useRef<{ content: string; key: string } | undefined>(
    undefined,
  );
  const cache = useQueryClient();
  const query = useQuery({
    queryKey: ["checkout", token],
    queryFn: () => api<CheckoutData>("/checkout", {}, token),
    enabled: !!token,
    retry: false,
    refetchInterval: (q) =>
      q.state.data?.payments.some((p) =>
        ["PROCESSING", "CAPTURE_PENDING", "UNKNOWN"].includes(p.state),
      )
        ? 2000
        : false,
  });
  const pay = useMutation({
    mutationFn: () => {
      const content = JSON.stringify({
        method,
        instrument: `${method.toLowerCase()}_${scenario}`,
      });
      if (
        reservation.current?.content !== content ||
        query.data?.payments[0]?.state === "FAILED"
      )
        reservation.current = { content, key: crypto.randomUUID() };
      return api<Payment>(
        "/checkout/payments",
        {
          ...post(JSON.parse(content)),
          headers: { "Idempotency-Key": reservation.current.key },
        },
        token,
      );
    },
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["checkout", token] }),
  });
  const recheck = useMutation({
    mutationFn: (id: string) =>
      api<Payment>(`/checkout/payments/${id}/recheck`, post(), token),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["checkout", token] }),
  });
  const payment = query.data?.payments[0];
  const pending =
    payment &&
    ["PROCESSING", "CAPTURE_PENDING", "UNKNOWN", "AUTHORIZED"].includes(
      payment.state,
    );
  const captured = payment?.state === "CAPTURED";
  const available =
    query.data &&
    query.data.order.status === "CREATED" &&
    new Date(query.data.order.expiresAt) > new Date();
  return (
    <div className="checkout-page">
      <div className="checkout-top">
        <Link className="brand" to="/">
          <ShieldCheck size={25} />
          Paytm <b>करो</b>
        </Link>
        <span className="small">Hosted checkout</span>
      </div>
      <main className="checkout-card">
        {!token ? (
          <Notice
            error={
              new Error(
                "This checkout link has no session token. Open a new checkout link from the merchant’s order.",
              )
            }
          />
        ) : query.isPending ? (
          <Loading />
        ) : query.isError ? (
          <Notice error={query.error} />
        ) : (
          query.data && (
            <>
              <div
                role="group"
                aria-label="Checkout language"
                style={{
                  display: "flex",
                  gap: 6,
                  justifyContent: "flex-end",
                  marginBottom: 10,
                }}
              >
                {LANG_OPTIONS.map((opt) => (
                  <button
                    key={opt.code}
                    type="button"
                    aria-pressed={lang === opt.code}
                    style={{
                      padding: "4px 10px",
                      fontSize: 12,
                      borderRadius: 999,
                      border: "1px solid #cadbea",
                      background: lang === opt.code ? "#075482" : "white",
                      color: lang === opt.code ? "white" : "#154368",
                      cursor: "pointer",
                    }}
                    onClick={() => {
                      stopSpeech();
                      setLang(opt.code);
                    }}
                  >
                    {opt.label}
                  </button>
                ))}
              </div>
              <div className="checkout-merchant">
                <div className="merchant-avatar">
                  {query.data.businessName.slice(0, 1).toUpperCase()}
                </div>
                <div>
                  <span className="small muted">{copy.paying}</span>
                  <h2>{query.data.businessName}</h2>
                </div>
              </div>
              <div className="checkout-amount">
                {money(query.data.order.amountPaise)}
              </div>
              <p className="muted">
                {query.data.order.description || "Synthetic payment"}
              </p>
              <div className="order-reference">
                Order <strong>{query.data.order.merchantReference}</strong>
              </div>
              {captured ? (
                <div className="payment-outcome success-outcome" role="status">
                  <CheckCircle2 size={38} />
                  <h2>{copy.capturedTitle}</h2>
                  <p>{copy.capturedBody}</p>
                  <code>{payment.id}</code>
                  <small>Provider reference: {payment.providerReference}</small>
                  {payment.journalId && (
                    <small>Posted ledger journal: {payment.journalId}</small>
                  )}
                  <Link to="/payments">Return to merchant payments</Link>
                </div>
              ) : pending ? (
                <div className="payment-outcome waiting-outcome" role="status">
                  <Badge value={payment.state} />
                  <h2>{copy.pendingTitle}</h2>
                  <p>{copy.pendingBody}</p>
                  <p className="small muted">{copy.guardianNote}</p>
                  <button
                    className="primary"
                    disabled={recheck.isPending}
                    onClick={() => recheck.mutate(payment.id)}
                  >
                    {recheck.isPending ? copy.recheckingBtn : copy.recheckBtn}
                  </button>
                  <code>{payment.id}</code>
                </div>
              ) : (
                <>
                  {payment?.state === "FAILED" && (
                    <div className="notice danger" role="status">
                      {copy.failedBanner}
                    </div>
                  )}
                  {available ? (
                    <>
                      {payment?.state === "FAILED" && (
                        <Advisor
                          token={token}
                          payment={payment}
                          choose={setMethod}
                          language={lang}
                        />
                      )}
                      <ConnectionCheck language={lang} onOffline={setOffline} />
                      <h3>{copy.chooseMethod}</h3>
                      <div className="method-picker">
                        <button
                          className={method === "UPI" ? "selected" : ""}
                          onClick={() => setMethod("UPI")}
                          aria-pressed={method === "UPI"}
                        >
                          <Smartphone size={20} />
                          UPI
                        </button>
                        <button
                          className={method === "CARD" ? "selected" : ""}
                          onClick={() => setMethod("CARD")}
                          aria-pressed={method === "CARD"}
                        >
                          <CreditCard size={20} />
                          Card
                        </button>
                      </div>
                      <label>
                        Synthetic instrument
                        <select
                          value={scenario}
                          onChange={(e) => setScenario(e.target.value)}
                        >
                          <option value="success">
                            Test instrument — successful payment
                          </option>
                          <option value="decline">
                            Test instrument — definitive decline
                          </option>
                          <option value="lost_response">
                            Test instrument — capture confirmation lost
                          </option>
                        </select>
                      </label>
                      <button
                        className="primary full"
                        disabled={pay.isPending || offline}
                        onClick={() => pay.mutate()}
                      >
                        {pay.isPending
                          ? "Contacting simulated provider…"
                          : `Pay ${money(query.data.order.amountPaise)} in simulation`}
                      </button>
                    </>
                  ) : (
                    <div className="notice">
                      This order is no longer payable. Ask the merchant for a
                      new order.
                    </div>
                  )}
                </>
              )}
              {payment && <PaymentTimeline id={payment.id} token={token} language={lang} />}
              <Notice error={pay.error ?? recheck.error} />
              <div className="checkout-disclaimer">
                <ShieldCheck size={16} />
                <p>{copy.disclaimer}</p>
              </div>
            </>
          )
        )}
      </main>
      <p className="checkout-footer">
        Synthetic payment · Provider capture and atomic ledger posting
      </p>
    </div>
  );
}
