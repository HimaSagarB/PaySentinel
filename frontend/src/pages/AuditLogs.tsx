import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { api } from "../api/client";
import { Empty, Loading, Notice } from "../components/Common";
import { date } from "../utils/format";
import type { Page } from "../types";

type AuditEvent = { id: string; actor_id: string | null; action: string; resource_id: string; correlation_id: string; created_at: string };
export default function AuditLogs() {
  const [page, setPage] = useState(0);
  const audit = useQuery({ queryKey: ["audit", page], queryFn: () => api<Page<AuditEvent>>(`/operations/audit?limit=20&offset=${page * 20}`) });
  return <><div className="page-heading"><div><span className="eyebrow">FINANCIAL OPERATIONS</span><h1>Audit logs</h1><p>Tenant-scoped actions with actor and correlation IDs.</p></div></div><Notice error={audit.error} /><section className="panel table-panel"><div className="section-title"><h2>Recorded actions</h2><span className="small muted">{audit.data?.total ?? "—"} total</span></div>{audit.isPending ? <Loading /> : audit.data?.items.length ? <div className="table-scroll"><table><thead><tr><th>Action</th><th>Actor</th><th>Resource</th><th>Correlation</th><th>When</th></tr></thead><tbody>{audit.data.items.map((event) => <tr key={event.id}><td>{event.action.replaceAll(".", " ")}</td><td className="reference">{event.actor_id?.slice(0, 12) ?? "System"}</td><td className="reference">{event.resource_id.slice(0, 12)}</td><td className="reference">{event.correlation_id.slice(0, 12)}</td><td>{date(event.created_at)}</td></tr>)}</tbody></table></div> : <Empty>No audit events for this tenant.</Empty>}<div className="pagination"><button disabled={!page} onClick={() => setPage((p) => p - 1)}>Previous</button><span>Page {page + 1}</span><button disabled={!audit.data || (page + 1) * 20 >= audit.data.total} onClick={() => setPage((p) => p + 1)}>Next</button></div></section></>;
}
