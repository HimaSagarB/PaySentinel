import type { ReactNode } from "react";

export function Notice({ error }: { error: Error | null }) {
  return error ? (
    <div className="notice danger" role="alert">
      {error.message}
    </div>
  ) : null;
}
export function Loading() {
  return (
    <p className="muted" role="status">
      Loading your workspace…
    </p>
  );
}
export function Badge({ value }: { value: string }) {
  const kind = ["CAPTURED", "PAID", "ACTIVE"].includes(value)
    ? "success"
    : ["FAILED", "CANCELLED", "REVOKED"].includes(value)
      ? "failed"
      : "waiting";
  return <span className={`badge ${kind}`}>{value.replaceAll("_", " ")}</span>;
}
export function Empty({ children }: { children: ReactNode }) {
  return <div className="empty-state">{children}</div>;
}
