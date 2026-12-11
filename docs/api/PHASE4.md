# Phase 4 API and webhook protocol

Routes use `/api/v1`. Browser writes require session cookies and a CSRF header. Merchant webhook routes require MERCHANT; engineering routes require ENGINEER and scope data to the user's merchant.

## Merchant configuration

- `POST /webhooks/endpoints` with `{ "url": "https://merchant.example/webhooks", "eventTypes": ["payment.captured"] }` returns endpoint metadata and a **one-time** `signingSecret`.
- `GET /webhooks/endpoints` lists active/disabled endpoints without secrets.
- `POST /webhooks/endpoints/{id}/rotate` returns a new one-time secret; `POST /webhooks/endpoints/{id}/disable` stops future attempts.
- `GET /webhooks/deliveries` returns a paged history; `GET /webhooks/deliveries/{id}/attempts` returns HTTP results and errors.
- `POST /webhooks/deliveries/{id}/replay` requeues a DEAD_LETTERED delivery.

## Engineering

- `GET /engineering/recovery-jobs` and `GET /engineering/recovery-jobs/{id}/attempts` expose durable recovery work and attempt history.
- `POST /engineering/recovery-jobs/{id}/recheck` queries the original provider for a pending or escalated operation.
- `GET /engineering/outbox` returns tenant-scoped queue depth, oldest pending age, recent events and errors.
- `POST /engineering/outbox/{id}/replay` requeues a DEAD_LETTERED publication.

## Verification example

For raw UTF-8 request body `body` and decimal Unix-seconds header `timestamp`, calculate `HMAC_SHA256(signingSecret, timestamp + "." + body)`, encode lowercase hex and compare in constant time with `X-PaySentinel-Signature` after the `v1=` prefix. Reject timestamps more than five minutes from local time. Deduplicate `X-PaySentinel-Event-Id` durably before applying a merchant side effect. The runnable Node example is in [merchant-demo/server.mjs](../../merchant-demo/server.mjs).

Webhook delivery is at least once. Retries can arrive with a fresh timestamp/signature but the same event ID. Do not treat Kafka offsets or HTTP responses as a payment ledger.
