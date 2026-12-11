# Phase 4 distributed reliability

All operations remain synthetic. The gateway database is authoritative for payments, journals and delivery intent. Kafka is a durable transport, not the ledger.

## Event path

Financial transitions insert versioned outbox events in the same PostgreSQL transaction as their state, journal and audit changes. A scheduled publisher claims due rows with `FOR UPDATE SKIP LOCKED`, an owner UUID and a 30-second lease. It publishes a JSON envelope to a three-partition Kafka topic using a merchant/aggregate partition key, then marks the row PUBLISHED. Transient failures set bounded exponential backoff with jitter; 20 failed attempts dead-letter the outbox row. Abandoned claims become eligible after lease expiry. An engineer can replay a tenant-scoped dead-lettered event.

Publication and the PostgreSQL status change cannot be atomic across systems. A crash between them can publish the same event twice. The Kafka consumer writes a `processed_events` marker and eligible `webhook_deliveries` in one database transaction. The event ID primary key and endpoint/event unique key make duplicate Kafka delivery harmless. Kafka consumer progress is committed only after the listener returns successfully. Event envelopes include event ID/type/schema version, merchant and aggregate identity/version, timestamp, correlation ID and payload. Ordering is per partition key, not global.

## Recovery

Discovery creates one durable job per stale/UNKNOWN payment, refund, remittance or settlement. Workers claim jobs with `SKIP LOCKED` and a 45-second lease, query the original provider outside any database lock, and let the existing state-checked flows post a confirmed outcome exactly once. Indeterminate results remain pending with backoff; after eight attempts they are escalated for manual investigation. Attempt rows retain each outcome. Engineering users can inspect and manually recheck their merchant's jobs. A missing provider record is never interpreted as proof of failure for an UNKNOWN operation.

## Webhooks

Merchants register endpoints and select event types. The 32-byte random signing secret is returned once, encrypted with AES-GCM in PostgreSQL, and can be rotated. Deliveries are persisted by the Kafka consumer before HTTP dispatch. Workers claim due rows with leases, send the original event envelope, and sign `timestamp + "." + raw UTF-8 body` with HMAC-SHA256. Headers are `X-PaySentinel-Event-Id`, `X-PaySentinel-Timestamp` and `X-PaySentinel-Signature: v1=<lowercase hex>`.

Any 2xx response acknowledges delivery. HTTP 429 and 5xx/network failures retry with bounded exponential backoff and jitter, honoring numeric `Retry-After` up to 300 seconds. Other 4xx and eight exhausted attempts dead-letter. Attempt history is durable; authorized merchants can replay dead-lettered deliveries. The sample merchant checks the timestamp within five minutes, compares HMAC digests in constant time and deduplicates event IDs in SQLite before applying a receipt update.

Public endpoint registration requires HTTPS on port 443 and rejects currently resolved private/loopback/link-local/multicast addresses. Delivery revalidates immediately before sending and refuses redirects. Explicit `WEBHOOK_ALLOW_LOOPBACK=true` permits only numeric `127.0.0.1` for isolated local development. DNS can still change between validation and the HTTP client's connection; a public deployment needs egress-level address restrictions or pinned DNS/network policy. The local default encryption key is for synthetic development and must be replaced outside it.

The scheduler pool has four threads, provider calls have two-second connection and five-second read timeouts, webhook HTTP calls have a five-second request timeout, and each poll has a bounded batch. This is a functional reliability implementation, not a throughput claim.
