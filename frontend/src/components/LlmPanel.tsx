import { useState, useId, useEffect } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Notice } from "./Common";
import { CHECKOUT_COPY, speakText, stopSpeech, type Lang } from "../utils/i18n";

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
  language = "en",
}: {
  caseId?: string;
  paymentId?: string;
  token?: string;
  language?: Lang;
}) {
  const prefix = useId();
  const finance = Boolean(caseId);
  const copy = CHECKOUT_COPY[language];
  const [input, setInput] = useState("");
  const [speaking, setSpeaking] = useState(false);
  const [audioMsg, setAudioMsg] = useState("");
  useEffect(() => () => stopSpeech(), []);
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
        post(
          finance ? { explanation: input } : { question: input, language },
        ),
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
      <h3>{finance ? "Investigate with AI" : copy.askHeading}</h3>
      <p>
        {finance
          ? "Compare a merchant explanation with recorded evidence. Use synthetic data only."
          : copy.askHint}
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
            : copy.askPlaceholder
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
            : copy.askBtn}
      </button>
      <Notice error={generate.error ?? saved.error} />
      {answer && (
        <div
          aria-live="polite"
          style={{
            marginTop: 12,
            paddingTop: 12,
            borderTop: "1px solid #d5e6f2",
          }}
        >
          <div
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "space-between",
              gap: 8,
              flexWrap: "wrap",
              marginBottom: 6,
            }}
          >
            <small>
              {answer.model} ·{" "}
              {new Date(answer.generatedAt).toLocaleTimeString([], {
                hour: "2-digit",
                minute: "2-digit",
              })}
              {finance ? " · AI draft" : ""}
            </small>
            {!finance && (
              <button
                type="button"
                className="compact-btn"
                onClick={() => {
                  setAudioMsg("");
                  if (speaking) {
                    stopSpeech();
                    setSpeaking(false);
                    return;
                  }
                  const ok = speakText(answer.summary, language, () =>
                    setSpeaking(false),
                  );
                  if (ok) setSpeaking(true);
                  else setAudioMsg(copy.audioUnavailable);
                }}
              >
                {speaking ? copy.stopAudio : `🔊 ${copy.listen}`}
              </button>
            )}
          </div>
          {audioMsg && <small>{audioMsg}</small>}
          <p style={{ fontSize: 15, lineHeight: 1.55, margin: "6px 0 10px" }}>
            {answer.summary}
          </p>
          <ul style={{ paddingLeft: 18, margin: "8px 0", fontSize: 14 }}>
            {answer.findings.map((f, i) => (
              <li key={i} style={{ marginBottom: 6, lineHeight: 1.5 }}>
                {f.text}
              </li>
            ))}
          </ul>
          {finance && (
            <p style={{ margin: "10px 0", fontWeight: 600, fontSize: 14 }}>
              Suggested review:{" "}
              <span>{answer.recommendation.replaceAll("_", " ")}</span>{" "}
              <small style={{ fontWeight: 400 }}>
                (human decides; no action executed)
              </small>
            </p>
          )}
          <details className="sources-drawer">
            <summary>
              {finance
                ? "Sources, follow-up questions & evidence"
                : "Sources & verification details"}
            </summary>
            {answer.questions.length > 0 && (
              <div style={{ margin: "10px 0" }}>
                <strong style={{ fontSize: 13 }}>Follow-up questions</strong>
                <ul style={{ paddingLeft: 18, margin: "4px 0", fontSize: 13 }}>
                  {answer.questions.map((q, i) => (
                    <li key={i}>{q}</li>
                  ))}
                </ul>
              </div>
            )}
            <div style={{ margin: "10px 0" }}>
              <strong style={{ fontSize: 13 }}>Citations by finding</strong>
              <ul style={{ paddingLeft: 18, margin: "4px 0", fontSize: 13 }}>
                {answer.findings.map((f, i) => (
                  <li key={i} style={{ marginBottom: 4 }}>
                    Finding {i + 1}:{" "}
                    {f.evidenceIds.map((id) => (
                      <button
                        key={id}
                        type="button"
                        className="cite-chip"
                        onClick={() => {
                          const source = document.getElementById(
                            `${prefix}-${id}`,
                          );
                          const details = source?.closest("details");
                          if (details) details.open = true;
                          source?.scrollIntoView({ block: "nearest" });
                          source?.focus();
                        }}
                      >
                        {id}
                      </button>
                    ))}
                  </li>
                ))}
              </ul>
            </div>
            <div className="evidence-scroll">
              {answer.evidence.map((e) => (
                <div
                  id={`${prefix}-${e.id}`}
                  key={e.id}
                  tabIndex={-1}
                  className="evidence-item"
                >
                  <strong>
                    {e.id} · {e.kind}
                  </strong>
                  <pre
                    style={{
                      whiteSpace: "pre-wrap",
                      overflowWrap: "anywhere",
                      fontSize: 12,
                      margin: "4px 0 0",
                    }}
                  >
                    {JSON.stringify(e.data, null, 2)}
                  </pre>
                </div>
              ))}
            </div>
            <small style={{ display: "block", marginTop: 8 }}>
              Snapshot only. Verify every claim against its source records.
            </small>
          </details>
        </div>
      )}
    </section>
  );
}
