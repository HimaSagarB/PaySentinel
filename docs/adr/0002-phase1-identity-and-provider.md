# ADR 0002 — Opaque sessions and independent provider evidence

Status: accepted and exercised in Phase 1. Date: 2026-12-07.

## Context

We need browser authentication that can be revoked, merchant-server credentials that cannot create more credentials, checkout access that cannot inspect other orders, and provider evidence independent from gateway state.

## Decision and alternatives

Use opaque access/refresh tokens, hash-persisted in PostgreSQL, with HttpOnly/SameSite cookies and CSRF. Alternative: JWTs in browser storage. Consequences: each request checks durable session state; revocation and role changes are immediate at the backend, and JavaScript cannot read auth cookies. Database availability remains an auth dependency. Per-tab refresh serialization limits rotation races; cross-tab coordination and password reset are pending.

Use a separate provider application/database and a service-token HTTP boundary. Alternative: a gateway bean returning randomized successes. Consequences: real startup/network failures and independently persisted debits can be observed; two PostgreSQL services consume more local resources. The provider shares a JVM only in integration tests as a separate web context, then is restarted against the same provider DB; local development runs a separate Java process.

Use deterministic HTTP 504 after the provider capture transaction commits for Phase 1 lost-confirmation testing. Alternative: requiring network fault tooling immediately. Consequences: precise commit-before-unavailable-confirmation evidence without introducing Toxiproxy before the laboratory phase; this does not claim a literal packet-drop experiment.

Implement order-creation durable idempotency now because it is an API requirement. Leave complete payment/refund idempotency and ledger/outbox atomicity in their roadmap phases. Alternative: claiming the schema alone provides a complete idempotency engine. Consequences: the present order reservation protects tested overlapping attempts, but the flagship financial storm test remains pending.

## Verified scope

30 backend tests, a live independent-merchant HTTP smoke test and browser checkout/recheck flow passed. See docs/verification/PHASE1.md for precise evidence and remaining limits. No accounting, webhook or general production reliability guarantee follows from Phase 1.
