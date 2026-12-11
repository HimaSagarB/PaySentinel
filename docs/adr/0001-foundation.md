# ADR 0001 — Transactional foundation

Status: accepted for Phase 0. Date: 2026-12-07.

## Context

We need inspectable financial records under concurrency and partial provider failure. We also need a system one developer can run and explain. Correctness takes priority over technology count.

## Selected approach and alternatives

- Java 21 / Spring Boot 3.5.16: mature transactions, security and testing with a conservative Boot 3 ecosystem. Alternative: Boot 4 / newer Java. Consequence: enforce Java 21 and evaluate upgrades deliberately. Java 26 installed on the host is intentionally not used.
- PostgreSQL: unique constraints, ACID, explicit locks and inspectable SQL. Alternative: document store or cache-led state. Consequence: a single authoritative database and a clear availability dependency.
- Modular monolith: one transactional boundary before distributing workers/providers. Alternative: early microservices. Consequence: package boundaries need enforcement as modules grow; independent provider persistence is still mandatory.
- Durable idempotency in PostgreSQL: atomically reserve tenant/scope/key, backed by business uniqueness. Alternative: Redis-only or check-then-insert. Consequence: recovery/retention are needed; a schema alone does not implement orchestration.
- Integer paise: explicit bounds and checked arithmetic. Alternative: binary floating point or unconstrained decimal scale. Consequence: rounding policy and aggregate overflow must be explicit.
- UNKNOWN payment state: preserve uncertainty and query original provider. Alternative: timeout-as-failure and blind failover. Consequence: pending operations can outlive an outage; safety and liveness are separate.
- Double-entry ledger (planned): balances derive from immutable balanced journals. Alternative: a mutable merchant balance. Consequence: more records and posting controls; funding/accounting policy must precede code.
- Explicit row locks with READ COMMITTED (planned): serialize short financial reservations and revalidate provider observations. Alternative: process-local locks or blanket serializable isolation. Consequence: consistent lock order and bounded deadlock retries.
- Transactional outbox + at-least-once consumers (planned): avoid payment/event dual writes. Alternative: synchronously publish after commit. Consequence: duplicates are expected and need durable consumer markers. No cross-system exactly-once claim.
- Kafka in Phase 4 (planned): event distribution after transactional correctness. Alternative: introducing broker-first complexity. Consequence: current Compose has no Kafka and no messaging guarantee yet.
- Redis is auxiliary: future atomic Lua rate limiting, never balance/idempotency authority. Alternative: cache-owned correctness. Consequence: define fail-conservative rate limits while database protections continue.
- Independent provider simulators (planned): separate credentials and persisted debits expose lost-response failures. Alternative: random success functions in the gateway. Consequence: additional processes/databases and cross-system evidence collection.
- Financial invariant checks (planned): independent persisted evidence, PASS/FAIL/INCONCLUSIVE rather than API-success assumptions. Alternative: dashboard counters. Consequence: snapshot/quiescence rules and evidence provenance.
- Docker Compose, later a single Compute Engine demonstration deployment (planned): avoid Kubernetes until operational needs justify it. Consequence: initial cloud demo will not claim high availability; paid resources need explicit approval.

## Limitations

This is a foundation decision record, not verification of future subsystems. Individual subsystem ADRs will be expanded with actual trade-offs and results in their phases. No public deployment, certification or production guarantee is implied.
