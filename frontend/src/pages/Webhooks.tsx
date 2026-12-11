import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import { date } from "../utils/format";
import type { Page } from "../types";

type Endpoint = {
  id: string;
  url: string;
  subscribedEvents: string[];
  status: string;
  secretVersion: number;
  createdAt: string;
};
type Issued = { endpoint: Endpoint; signingSecret: string };
type Delivery = {
  id: string;
  event_id: string;
  endpoint_id: string;
  status: string;
  attempts: number;
  last_status: number | null;
  last_error: string | null;
  created_at: string;
};
const choices = [
  "payment.captured",
  "payment.failed",
  "payment.unknown",
  "refund.succeeded",
  "refund.failed",
  "settlement.completed",
  "reconciliation.discrepancy_detected",
];

export default function Webhooks() {
  const cache = useQueryClient();
  const [url, setUrl] = useState("");
  const [events, setEvents] = useState<string[]>(["payment.captured"]);
  const [issued, setIssued] = useState<Issued>();
  const endpoints = useQuery({
    queryKey: ["webhook-endpoints"],
    queryFn: () => api<Endpoint[]>("/webhooks/endpoints"),
  });
  const deliveries = useQuery({
    queryKey: ["webhook-deliveries"],
    queryFn: () => api<Page<Delivery>>("/webhooks/deliveries?limit=20"),
    refetchInterval: 5000,
  });
  const create = useMutation({
    mutationFn: () =>
      api<Issued>("/webhooks/endpoints", post({ url, eventTypes: events })),
    onSuccess: (value) => {
      setIssued(value);
      void cache.invalidateQueries({ queryKey: ["webhook-endpoints"] });
    },
  });
  const rotate = useMutation({
    mutationFn: (id: string) =>
      api<Issued>(`/webhooks/endpoints/${id}/rotate`, post()),
    onSuccess: (value) => {
      setIssued(value);
      void cache.invalidateQueries({ queryKey: ["webhook-endpoints"] });
    },
  });
  const disable = useMutation({
    mutationFn: (id: string) =>
      api<Endpoint>(`/webhooks/endpoints/${id}/disable`, post()),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["webhook-endpoints"] }),
  });
  const replay = useMutation({
    mutationFn: (id: string) =>
      api(`/webhooks/deliveries/${id}/replay`, post()),
    onSuccess: () =>
      void cache.invalidateQueries({ queryKey: ["webhook-deliveries"] }),
  });
  const toggle = (type: string) =>
    setEvents((current) =>
      current.includes(type)
        ? current.filter((x) => x !== type)
        : [...current, type],
    );
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h1>Webhooks</h1>
          <p>Receive signed financial events with durable retries.</p>
        </div>
      </div>
      <Notice
        error={
          endpoints.error ??
          deliveries.error ??
          create.error ??
          rotate.error ??
          disable.error ??
          replay.error
        }
      />
      <section className="panel">
        <div className="section-title">
          <h2>Add endpoint</h2>
        </div>
        <div className="financial-form">
          <label>
            Destination URL
            <input
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              placeholder="https://merchant.example/webhooks"
            />
          </label>
          <div>
            <strong>Events</strong>
            <div>
              {choices.map((type) => (
                <label key={type} className="small">
                  <input
                    type="checkbox"
                    checked={events.includes(type)}
                    onChange={() => toggle(type)}
                  />{" "}
                  {type}
                </label>
              ))}
            </div>
          </div>
          <button
            className="primary"
            disabled={create.isPending || !url || events.length === 0}
            onClick={() => create.mutate()}
          >
            Create endpoint
          </button>
        </div>
        {issued && (
          <div className="notice">
            <strong>Signing secret — copy now</strong>
            <p className="reference">{issued.signingSecret}</p>
            <p>
              This secret will not be shown again. Version{" "}
              {issued.endpoint.secretVersion}.
            </p>
            <button onClick={() => setIssued(undefined)}>Done</button>
          </div>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Endpoints</h2>
        </div>
        {endpoints.isPending ? (
          <Loading />
        ) : !endpoints.data?.length ? (
          <Empty>
            <strong>No endpoints</strong>
            <p>Register a destination to receive selected events.</p>
          </Empty>
        ) : (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>URL</th>
                  <th>Events</th>
                  <th>Status</th>
                  <th>Secret</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {endpoints.data.map((e) => (
                  <tr key={e.id}>
                    <td className="reference">{e.url}</td>
                    <td>{e.subscribedEvents.join(", ")}</td>
                    <td>
                      <Badge value={e.status} />
                    </td>
                    <td>Version {e.secretVersion}</td>
                    <td>
                      <button onClick={() => rotate.mutate(e.id)}>
                        Rotate
                      </button>{" "}
                      {e.status === "ACTIVE" && (
                        <button onClick={() => disable.mutate(e.id)}>
                          Disable
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Delivery history</h2>
        </div>
        {deliveries.isPending ? (
          <Loading />
        ) : !deliveries.data?.items.length ? (
          <Empty>
            <strong>No deliveries yet</strong>
            <p>
              New subscribed events will appear here after Kafka processing.
            </p>
          </Empty>
        ) : (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Event</th>
                  <th>Created</th>
                  <th>Status</th>
                  <th>Attempts</th>
                  <th>Last response</th>
                  <th>Action</th>
                </tr>
              </thead>
              <tbody>
                {deliveries.data.items.map((d) => (
                  <tr key={d.id}>
                    <td className="reference">{d.event_id.slice(0, 12)}</td>
                    <td>{date(d.created_at)}</td>
                    <td>
                      <Badge value={d.status} />
                    </td>
                    <td>{d.attempts}</td>
                    <td>{d.last_status ?? d.last_error ?? "—"}</td>
                    <td>
                      {d.status === "DEAD_LETTERED" && (
                        <button onClick={() => replay.mutate(d.id)}>
                          Replay
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  );
}
