import { useState, useId } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Notice } from "./Common";

type Answer = {
  model: string;
  generatedAt: string;
  summary: string;
  findings: { text: string; evidenceIds: string[] }[];
  questions: string[];
  recommendation: string;
  evidence: { id: string; kind: string; data: unknown }[];
};

export function LlmPanel({
  caseId,
  paymentId,
  token,
}: {
  caseId?: string;
  paymentId?: string;
  token?: string;
}) {
  const prefix = useId();
  const finance = Boolean(caseId);
  const [input, setInput] = useState("");
  const path = finance
    ? `/operations/intelligence/${caseId}/investigation`
    : `/checkout/payments/${paymentId}/assistant`;
  const saved = useQuery({
    queryKey: ["investigation", caseId],
    queryFn: () => api<{ configured: boolean; result: Partial<Answer> }>(path),
    enabled: finance,
    retry: false,
  });
  const generate = useMutation({
    mutationFn: () =>
      api<Answer>(
        path,
        post(finance ? { explanation: input } : { question: input }),
        token,
      ),
    onSuccess: () => {
      if (finance) void saved.refetch();
    },
  });
  const answer =
    generate.data ??
    (saved.data?.result.summary ? (saved.data.result as Answer) : undefined);
  return (
    <section
      className="advice"
      aria-label={finance ? "AI investigation" : "Payment assistant"}
    >
      <h3>{finance ? "Investigate with AI" : "Ask about this payment"}</h3>
      <p>
        {finance
          ? "Compare a merchant explanation with recorded evidence. Use synthetic data only."
          : "Get an explanation of this payment and its recovery advice. Do not enter card or bank details."}
      </p>
      {finance && saved.data?.configured === false && (
        <p role="status">AI is not configured on the backend yet.</p>
      )}
      <label htmlFor={prefix + "input"}>
        {finance
          ? "Merchant explanation (optional, unverified)"
          : "Your question"}
      </label>
      <textarea
        id={prefix + "input"}
        value={input}
        disabled={generate.isPending}
        maxLength={finance ? 3000 : 500}
        onChange={(e) => {
          setInput(e.target.value);
          generate.reset();
        }}
        rows={3}
        placeholder={
          finance
            ? "Customer returned an accessory worth ₹500…"
            : "Why was card recommended?"
        }
      />
      <button
        type="button"
        disabled={generate.isPending || (!finance && !input.trim())}
        onClick={() => generate.mutate()}
      >
        {generate.isPending
          ? "Reading evidence…"
          : finance
            ? "Generate investigation"
            : "Ask AI"}
      </button>
      <Notice error={generate.error ?? saved.error} />
      {answer && (
        <div aria-live="polite">
          <small>
            {answer.model} · {new Date(answer.generatedAt).toLocaleString()} ·
            AI draft
          </small>
          <p>
            Snapshot only. New events or edits require a new investigation.
            Verify every claim against its sources.
          </p>
          <p>{answer.summary}</p>
          <ul>
            {answer.findings.map((f, i) => (
              <li key={i}>
                {f.text}{" "}
                {f.evidenceIds.map((id) => (
                  <button
                    key={id}
                    type="button"
                    onClick={() => {
                      const source = document.getElementById(`${prefix}-${id}`);
                      const details = source?.closest("details");
                      if (details) details.open = true;
                      source?.scrollIntoView({ block: "nearest" });
                      source?.focus();
                    }}
                  >
                    [{id}]{" "}
                  </button>
                ))}
              </li>
            ))}
          </ul>
          {answer.questions.length > 0 && (
            <>
              <h4>Questions to resolve</h4>
              <ul>
                {answer.questions.map((q, i) => (
                  <li key={i}>{q}</li>
                ))}
              </ul>
            </>
          )}
          <p>
            Suggested review: {answer.recommendation.replaceAll("_", " ")}. No
            payment or review decision was executed.
          </p>
          <details>
            <summary>Evidence snapshot</summary>
            {answer.evidence.map((e) => (
              <div id={`${prefix}-${e.id}`} key={e.id} tabIndex={-1}>
                <strong>
                  {e.id} · {e.kind}
                </strong>
                <pre
                  style={{ whiteSpace: "pre-wrap", overflowWrap: "anywhere" }}
                >
                  {JSON.stringify(e.data, null, 2)}
                </pre>
              </div>
            ))}
          </details>
        </div>
      )}
    </section>
  );
}
