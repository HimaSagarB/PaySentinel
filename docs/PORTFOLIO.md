# PaySentinel: project walkthrough

PaySentinel is a **synthetic payment infrastructure and financial consistency project**. It demonstrates how to preserve a correct financial record when providers time out, requests repeat, workers crash, and events arrive more than once. No real payment network or banking credentials are used.

![Synthetic merchant overview](images/merchant-overview.png)

[Payment inspector screenshot](images/payment-inspector.png) · [Step-by-step live demo](DEMO.md) · [Interview preparation](INTERVIEW.md)

## What to show in a demo

1. Register a merchant and create an INR order in the [merchant workspace](../README.md#local-start).
2. Complete hosted checkout using a synthetic successful instrument. Inspect the payment state history, provider attempts, routing decision, journal, and outbox event in the transaction inspector.
3. Repeat checkout with the same idempotency key. The logical payment, provider debit, and capture journal remain single.
4. Use the lost-confirmation instrument. The payment becomes `UNKNOWN`; recheck the original provider to resolve it without another debit.
5. Show a refund, provider remittance, funded settlement, and reconciliation investigation. The [accounting policy](architecture/ACCOUNTING_POLICY.md) explains the entries.
6. Open the reliability lab reports. The [Phase 6 suite](verification/PHASE6.md) exercised 17 isolated fault scenarios. [Phase 7](verification/PHASE7.md) added configurable runs and observable dashboards.

## Architecture at a glance

The Java gateway owns orders, payment state, idempotency, the double-entry ledger, and a transactional outbox in PostgreSQL. Three independent provider simulators keep their own PostgreSQL databases; provider calls occur outside gateway locking transactions. Kafka distributes committed events, and durable workers handle recovery and signed webhooks. Redis supports atomic velocity limits. React provides merchant, finance, engineering, and read-only auditor views. Prometheus, Grafana, and Tempo expose metrics and traces.

The [foundation architecture](architecture/FOUNDATION.md), [schema](database/SCHEMA.md), [threat model](security/THREAT_MODEL.md), and [master specification](MASTER_SPECIFICATION.md) give the detailed design and intended scope. The [OpenAPI document](api/openapi.json) describes the HTTP contract.

## Evidence and honest scope

The [project status](../PROJECT_STATUS.md) links verification for each completed phase. The latest full backend suite passed 56 tests; the frontend build and lint passed. The laboratory reports are **local synthetic correctness evidence**, including a 1,000-request socket-level duplicate storm and independently checked financial invariants. They are not production throughput benchmarks. A curated suite index and three Phase 7 runs are kept in `experiments/reports/`; subsequent generated runs stay local unless deliberately reviewed and selected.

Phase 8 hardening and local benchmarks are documented in the [verification record](verification/PHASE8.md) and [benchmark report](benchmarks/PHASE8.md). Phase 9 local packaging is verified, while live cloud deployment remains optional. Positive merchant credit limits, correction approvals, host-level webhook egress policy and fresh advisory scans are outstanding. The Spring Boot 4.2 upgrade and DNS-pinned webhook sender pass local tests. This repository is a working local demonstration, not a production payment service.

## Reproduce locally

Follow the [prerequisites and local start](../README.md#prerequisites). Use `make test` for unit/frontend checks, `make test-integration` for Testcontainers-backed tests, and `make experiment` for the isolated reliability suite. `make observability` starts the local monitoring stack. Docker is required for integration tests and experiments. The commands use only synthetic data; `.env` and generated databases are excluded from Git.

## Phase 9 package

[CI workflow](../.github/workflows/ci.yml) checks backend, frontend, browser and container builds; it has run on GitHub; the latest CI result is available on the [Actions page](https://github.com/HimaSagarB/PaySentinel/actions). [Deployment plan](deployment/README.md) lists required security work, cost approval, backups and cleanup before any public VM. [Architecture diagrams](architecture/DIAGRAMS.md) and [decision records](architecture/DECISIONS.md) explain the design. The [public repository](https://github.com/HimaSagarB/PaySentinel) is the portfolio deliverable; live hosting is optional.
