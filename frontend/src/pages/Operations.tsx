import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { money } from "../utils/format";
import type {
  Discrepancy,
  Page,
  Payment,
  ReconciliationReport,
  ReconciliationRun,
  Remittance,
  Settlement,
} from "../types";

type SettlementSchedule = {
  cadence: "MANUAL" | "DAILY" | "WEEKLY";
  nextRunAt: string | null;
  minimumPaise: number;
};

function paise(value: string) {
  if (!/^\d{1,9}(\.\d{1,2})?$/.test(value))
    throw new Error("Enter a valid INR amount.");
  const [whole, fraction = ""] = value.split(".");
  return Number(whole) * 100 + Number(fraction.padEnd(2, "0"));
}

export default function Operations() {
  const cache = useQueryClient();
  const [paymentId, setPaymentId] = useState("");
  const [scheduleCadence, setScheduleCadence] =
    useState<SettlementSchedule["cadence"]>("MANUAL");
  const [scheduleNext, setScheduleNext] = useState("");
  const [scheduleMinimum, setScheduleMinimum] = useState("1.00");
  const [settlementAmount, setSettlementAmount] = useState("");
  const [settlementReference, setSettlementReference] = useState(
    () => `SET-${crypto.randomUUID()}`,
  );
  const [settlementScenario, setSettlementScenario] = useState("success");
  const [settlementKey, setSettlementKey] = useState(() => crypto.randomUUID());
  const [reportId, setReportId] = useState("");
  const [file, setFile] = useState<File>();
  const [reason, setReason] = useState("");
  const [selectedCase, setSelectedCase] = useState("");
  const [caseAction, setCaseAction] = useState("ACKNOWLEDGE");
  const [error, setError] = useState<Error>();
  const payments = useQuery({
    queryKey: ["ops-payments"],
    queryFn: () => api<Page<Payment>>("/payments?limit=100&offset=0"),
  });
  const schedule = useQuery({
    queryKey: ["settlement-schedule"],
    queryFn: () => api<SettlementSchedule>("/operations/settlement-schedule"),
  });
  const saveSchedule = useMutation({
    mutationFn: () =>
      api<SettlementSchedule>("/operations/settlement-schedule", {
        method: "PUT",
        body: JSON.stringify({
          cadence: scheduleCadence,
          nextRunAt:
            scheduleCadence === "MANUAL"
              ? null
              : new Date(scheduleNext).toISOString(),
          minimumPaise: paise(scheduleMinimum),
        }),
      }),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["settlement-schedule"] }),
  });
  const reports = useQuery({
    queryKey: ["reconciliation-reports"],
    queryFn: () =>
      api<Page<ReconciliationReport>>(
        "/operations/reconciliation/reports?limit=20&offset=0",
      ),
  });
  const cases = useQuery({
    queryKey: ["reconciliation-cases"],
    queryFn: () =>
      api<Page<Discrepancy>>(
        "/operations/reconciliation/discrepancies?limit=20&offset=0",
      ),
  });
  const caseHistory = useQuery({
    queryKey: ["reconciliation-case-history", selectedCase],
    queryFn: () =>
      api<
        {
          actor_id: string | null;
          action: string;
          detail: string;
          created_at: string;
        }[]
      >(`/operations/reconciliation/discrepancies/${selectedCase}/history`),
    enabled: !!selectedCase,
  });
  const remit = useMutation({
    mutationFn: (id: string) =>
      api<Remittance>(`/operations/remittances/${id}/run`, post()),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["remittances"] }),
  });
  const settle = useMutation({
    mutationFn: (value: number) =>
      api<Settlement>("/operations/settlements/run", {
        ...post({
          businessReference: settlementReference,
          amountPaise: value,
          scenario: settlementScenario,
        }),
        headers: { "Idempotency-Key": settlementKey },
      }),
    onSuccess: () => {
      void cache.invalidateQueries({ queryKey: ["settlements"] });
      void cache.invalidateQueries({ queryKey: ["ledger"] });
    },
  });
  const fetchReport = useMutation({
    mutationFn: () =>
      api<ReconciliationReport>("/operations/reconciliation/fetch", post()),
    onSuccess: (r) => {
      setReportId(r.id);
      void cache.invalidateQueries({ queryKey: ["reconciliation-reports"] });
    },
  });
  const importReport = useMutation({
    mutationFn: async (selected: File) =>
      api<ReconciliationReport>("/operations/reconciliation/import", {
        method: "POST",
        body: await selected.text(),
        headers: { "Content-Type": "text/csv", "X-Report-Name": selected.name },
      }),
    onSuccess: (r) => {
      setReportId(r.id);
      void cache.invalidateQueries({ queryKey: ["reconciliation-reports"] });
    },
  });
  const run = useMutation({
    mutationFn: (id: string) =>
      api<ReconciliationRun>(
        "/operations/reconciliation/run",
        post({ reportId: id }),
      ),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["reconciliation-cases"] }),
  });
  const resolve = useMutation({
    mutationFn: (id: string) =>
      api(
        `/operations/reconciliation/discrepancies/${id}/resolve`,
        post({ action: caseAction, reason }),
      ),
    onSuccess: () => {
      setReason("");
      void cache.invalidateQueries({ queryKey: ["reconciliation-cases"] });
      void cache.invalidateQueries({
        queryKey: ["reconciliation-case-history"],
      });
    },
  });
  const submitSettlement = () => {
    try {
      const amount = paise(settlementAmount);
      if (amount <= 0) throw new Error("Settlement amount must be positive.");
      setError(undefined);
      settle.mutate(amount);
    } catch (cause) {
      setError(cause as Error);
    }
  };
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">FINANCIAL OPERATIONS</span>
          <h1>Operations</h1>
          <p>
            Confirm provider funds, reserve merchant payouts, and investigate
            external reports.
          </p>
        </div>
      </div>
      <Notice
        error={
          error ??
          remit.error ??
          settle.error ??
          saveSchedule.error ??
          schedule.error ??
          fetchReport.error ??
          importReport.error ??
          run.error ??
          resolve.error ??
          cases.error
        }
      />
      <section className="panel">
        <div className="section-title">
          <h2>Provider remittance</h2>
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
          <button
            className="primary"
            disabled={!paymentId || remit.isPending}
            onClick={() => remit.mutate(paymentId)}
          >
            Confirm original provider remittance
          </button>
        </div>
        {remit.data && (
          <p role="status">
            {remit.data.status} · received {money(remit.data.amountPaise)} ·
            merchant funded {money(remit.data.fundedPaise)}
          </p>
        )}
      </section>
      <section className="panel">
        <div className="section-title">
          <h2>Merchant settlement</h2>
        </div>
        <div className="financial-form">
          <label>
            Batch reference
            <input
              value={settlementReference}
              onChange={(e) => {
                setSettlementReference(e.target.value);
                setSettlementKey(crypto.randomUUID());
              }}
            />
          </label>
          <label>
            Amount (INR)
            <input
              inputMode="decimal"
              value={settlementAmount}
              onChange={(e) => {
                setSettlementAmount(e.target.value);
                setSettlementKey(crypto.randomUUID());
              }}
              placeholder="980.00"
            />
          </label>
          <label>
            Payout outcome
            <select
              value={settlementScenario}
              onChange={(e) => {
                setSettlementScenario(e.target.value);
                setSettlementKey(crypto.randomUUID());
              }}
            >
              <option value="success">Successful payout</option>
              <option value="decline">Definitive failure</option>
              <option value="lost_response">Confirmation lost</option>
            </select>
          </label>
          <button
            className="primary"
            disabled={settle.isPending}
            onClick={submitSettlement}
          >
            Run synthetic payout
          </button>
        </div>
        {settle.data && (
          <p role="status">
            {settle.data.status} · {settle.data.businessReference} ·{" "}
            {money(settle.data.amountPaise)}
            {settle.data.status === "UNKNOWN" && (
              <span>
                {" "}
                · Recheck the original payout through the operations API before
                another batch.
              </span>
            )}
          </p>
        )}
      </section>
      <section className="panel">
        <div className="section-title">
          <h2>Settlement schedule</h2>
        </div>
        <p>
          Automatic payouts use only confirmed provider funding and available
          merchant payable. Manual payouts remain available above.
        </p>
        {schedule.isLoading ? (
          <Loading />
        ) : (
          <p>
            Current policy: {schedule.data?.cadence ?? "MANUAL"}
            {schedule.data?.nextRunAt &&
              ` · next ${new Date(schedule.data.nextRunAt).toLocaleString()}`}
            {schedule.data && ` · minimum ${money(schedule.data.minimumPaise)}`}
          </p>
        )}
        <div className="financial-form">
          <label>
            Cadence
            <select
              value={scheduleCadence}
              onChange={(e) =>
                setScheduleCadence(
                  e.target.value as SettlementSchedule["cadence"],
                )
              }
            >
              <option value="MANUAL">Manual only</option>
              <option value="DAILY">Daily</option>
              <option value="WEEKLY">Weekly</option>
            </select>
          </label>
          {scheduleCadence !== "MANUAL" && (
            <label>
              First run (local time)
              <input
                type="datetime-local"
                value={scheduleNext}
                onChange={(e) => setScheduleNext(e.target.value)}
              />
            </label>
          )}
          <label>
            Minimum funded amount (INR)
            <input
              inputMode="decimal"
              value={scheduleMinimum}
              onChange={(e) => setScheduleMinimum(e.target.value)}
            />
          </label>
          <button
            className="primary"
            disabled={
              saveSchedule.isPending ||
              (scheduleCadence !== "MANUAL" && !scheduleNext)
            }
            onClick={() => {
              try {
                setError(undefined);
                saveSchedule.mutate();
              } catch (cause) {
                setError(cause as Error);
              }
            }}
          >
            Save schedule
          </button>
        </div>
      </section>
      <section className="panel">
        <div className="section-title">
          <h2>Provider reconciliation</h2>
        </div>
        <div className="financial-form">
          <button
            disabled={fetchReport.isPending}
            onClick={() => fetchReport.mutate()}
          >
            Fetch independent provider report
          </button>
          <label>
            Or import CSV
            <input
              type="file"
              accept=".csv,text/csv"
              onChange={(e) => setFile(e.target.files?.[0])}
            />
          </label>
          <button
            disabled={!file || importReport.isPending}
            onClick={() => file && importReport.mutate(file)}
          >
            Import report
          </button>
        </div>
        <div className="financial-form">
          <label>
            Evidence report
            <select
              value={reportId}
              onChange={(e) => setReportId(e.target.value)}
            >
              <option value="">Choose a report</option>
              {reports.data?.items.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.reportName} · {r.rowCount} rows · {r.id.slice(0, 8)}
                </option>
              ))}
            </select>
          </label>
          <button
            className="primary"
            disabled={!reportId || run.isPending}
            onClick={() => run.mutate(reportId)}
          >
            Run reconciliation
          </button>
        </div>
        {run.data && (
          <p role="status">
            {run.data.rowCount} rows checked · {run.data.discrepancyCount}{" "}
            discrepancies
          </p>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Investigation cases</h2>
          <span className="small muted">{cases.data?.total ?? "—"} total</span>
        </div>
        {cases.isPending ? (
          <Loading />
        ) : cases.data?.items.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Classification</th>
                  <th>Reference</th>
                  <th>Amount</th>
                  <th>Severity</th>
                  <th>Status</th>
                  <th>Investigation</th>
                </tr>
              </thead>
              <tbody>
                {cases.data.items.map((c) => (
                  <tr key={c.id}>
                    <td>{c.classification.replaceAll("_", " ")}</td>
                    <td className="reference">{c.reference}</td>
                    <td>{money(c.affected_amount_paise)}</td>
                    <td>{c.severity}</td>
                    <td>
                      <Badge value={c.status} />
                    </td>
                    <td>
                      <button onClick={() => setSelectedCase(c.id)}>
                        Inspect
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <Empty>No discrepancies for this tenant.</Empty>
        )}
        <div className="financial-form">
          <label>
            Case ID
            <input
              value={selectedCase}
              readOnly
              placeholder="Select a case above"
            />
          </label>
          <label>
            Action
            <select
              value={caseAction}
              onChange={(e) => setCaseAction(e.target.value)}
            >
              <option value="ACKNOWLEDGE">Acknowledge</option>
              <option value="TIMING_RESOLVED">Timing resolved</option>
              <option value="ESCALATED">Escalate</option>
            </select>
          </label>
          <label>
            Resolution reason
            <input
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="Evidence and investigation result"
            />
          </label>
          <button
            disabled={
              !selectedCase || reason.trim().length < 10 || resolve.isPending
            }
            onClick={() => resolve.mutate(selectedCase)}
          >
            Record investigation action
          </button>
        </div>
        <p className="small muted">
          Acknowledgement records actor, reason, evidence and case history. It
          does not alter posted financial records.
        </p>
        {selectedCase && (
          <div>
            <h3>Case history</h3>
            <Notice error={caseHistory.error} />
            {caseHistory.isPending ? (
              <Loading />
            ) : (
              caseHistory.data?.map((entry, index) => (
                <p className="trace-item" key={index}>
                  {entry.action} · {entry.detail} · {entry.created_at}
                </p>
              ))
            )}
          </div>
        )}
      </section>
    </>
  );
}
