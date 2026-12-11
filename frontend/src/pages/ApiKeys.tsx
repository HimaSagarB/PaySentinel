import { date } from "../utils/format";
import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api, post } from "../api/client";
import { Badge, Empty, Loading, Notice } from "../components/Common";
import type { ApiKey, IssuedKey } from "../types";

export default function ApiKeys() {
  const [name, setName] = useState("");
  const cache = useQueryClient();
  const keys = useQuery({
    queryKey: ["api-keys"],
    queryFn: () => api<ApiKey[]>("/merchants/api-keys"),
  });
  const issued = useMutation({
    mutationFn: ({ id, name }: { id?: string; name?: string }) =>
      api<IssuedKey>(
        id ? `/merchants/api-keys/${id}/rotate` : "/merchants/api-keys",
        post(id ? undefined : { name }),
      ),
    onSuccess: () => {
      setName("");
      void cache.invalidateQueries({ queryKey: ["api-keys"] });
    },
  });
  const revoke = useMutation({
    mutationFn: (id: string) =>
      api<void>(`/merchants/api-keys/${id}`, { method: "DELETE" }),
    onSuccess: () => void cache.invalidateQueries({ queryKey: ["api-keys"] }),
  });
  return (
    <>
      <div className="page-heading">
        <div>
          <span className="eyebrow">DEVELOPER SETTINGS</span>
          <h1>API keys</h1>
          <p>
            Credentials scoped to this merchant. Secrets are displayed once.
          </p>
        </div>
      </div>
      <section className="panel">
        <form
          className="inline-form"
          onSubmit={(e) => {
            e.preventDefault();
            issued.mutate({ name });
          }}
        >
          <label>
            Key name
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Local integration"
              maxLength={80}
              required
            />
          </label>
          <button
            className="primary"
            disabled={issued.isPending || !name.trim()}
          >
            Create API key
          </button>
        </form>
        <Notice error={issued.error ?? revoke.error} />
        {issued.data && (
          <div className="secret-panel" role="status">
            <strong>Save this secret now</strong>
            <p>
              It is stored as a hash and cannot be retrieved later. Rotation
              immediately revokes the previous key.
            </p>
            <code>{issued.data.secret}</code>
            <button onClick={() => issued.reset()}>
              I’ve saved it — dismiss secret
            </button>
          </div>
        )}
      </section>
      <section className="panel table-panel">
        <div className="section-title">
          <h2>Merchant credentials</h2>
        </div>
        <Notice error={keys.error} />
        {keys.isPending ? (
          <Loading />
        ) : keys.data?.length ? (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Prefix</th>
                  <th>Status</th>
                  <th>Created</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {keys.data.map((key) => (
                  <tr key={key.id}>
                    <td>{key.name}</td>
                    <td>
                      <code>{key.prefix}…</code>
                    </td>
                    <td>
                      <Badge value={key.revokedAt ? "REVOKED" : "ACTIVE"} />
                    </td>
                    <td className="small muted">{date(key.createdAt)}</td>
                    <td>
                      {!key.revokedAt && (
                        <div className="row-actions">
                          <button
                            disabled={issued.isPending}
                            onClick={() => issued.mutate({ id: key.id })}
                          >
                            Rotate
                          </button>
                          <button
                            disabled={revoke.isPending}
                            onClick={() => revoke.mutate(key.id)}
                          >
                            Revoke
                          </button>
                        </div>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          !keys.isError && (
            <Empty>
              No credentials created. Generate a key for your server-side
              merchant integration.
            </Empty>
          )
        )}
      </section>
      <div className="notice">
        <p>
          Send API keys using <code>Authorization: Bearer &lt;secret&gt;</code>{" "}
          from your server. Never embed merchant keys in customer-facing
          JavaScript.
        </p>
      </div>
    </>
  );
}
