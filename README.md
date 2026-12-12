# PaySentinel

[![PaySentinel CI](https://github.com/HimaSagarB/PaySentinel/actions/workflows/ci.yml/badge.svg)](https://github.com/HimaSagarB/PaySentinel/actions/workflows/ci.yml)

**Fault-tolerant payment infrastructure with a verifiable financial record.** PaySentinel is a local, synthetic payment platform that keeps one logical payment and one balanced ledger posting when requests repeat, providers time out, or workers restart. It is built as an engineering portfolio project; no real money or payment credentials are involved.

![Merchant overview with synthetic transactions](docs/images/merchant-overview.png)

[Explore the demo](docs/DEMO.md) · [Architecture](docs/architecture/DIAGRAMS.md) · [Payment inspector](docs/images/payment-inspector.png) · [Verification evidence](PROJECT_STATUS.md)

## What it demonstrates

| Challenge | Implemented approach |
| --- | --- |
| Duplicate checkout requests | Durable, payment-scoped idempotency and stable provider operation keys; a 1,000-request correctness test observed one payment, debit and capture journal. |
| Lost provider confirmation | Preserve `UNKNOWN`, then query the original provider and operation before posting the result. |
| Financial consistency | Atomic payment state, double-entry capture journal and outbox write; restricted, immutable posted entries and an independent invariant checker. |
| Worker and network failures | Leased recovery, Kafka-backed outbox delivery, idempotent consumption and signed webhooks with retry and dead-letter handling. |
| Provider and merchant isolation | Three independent provider services and databases, tenant-scoped APIs, role-gated operations, routing controls and risk limits. |

The platform also covers partial refunds, provider remittance, funded settlements, reconciliation, a merchant storefront, and merchant/finance/engineering views. [The portfolio walkthrough](docs/PORTFOLIO.md) connects those flows to the implementation and evidence.

**Evidence:** [GitHub CI](https://github.com/HimaSagarB/PaySentinel/actions/runs/49004639986) passed backend, frontend, browser checkout and critical-severity image scans. The backend suite passed **56 tests**; the [reliability lab](docs/verification/PHASE6.md) passed **17 isolated fault scenarios**. The [independent financial checker](docs/verification/PHASE9.md) passed **19 applicable checks** on a quiescent local stack. These are synthetic correctness results, not production throughput or availability claims.

## Architecture

```mermaid
flowchart LR
    UI[React merchant workspace<br/>and hosted checkout] --> API[Spring Boot payment core]
    Demo[Independent merchant storefront] --> API
    API --> DB[(Gateway PostgreSQL<br/>state, ledger, outbox)]
    API --> Providers[Alpha / Beta / Gamma<br/>independent simulators]
    Providers --> PDB[(Three provider databases)]
    API --> Redis[(Redis risk limits)]
    DB --> Publisher[Leased outbox publisher]
    Publisher --> Kafka[(Kafka)]
    Kafka --> Workers[Idempotent consumer and webhook worker]
    Workers -->|Signed webhook| Demo
```

Provider calls happen outside gateway database locks. PostgreSQL is authoritative for payments and accounting; Kafka distributes committed events. See the [system and failure sequence diagrams](docs/architecture/DIAGRAMS.md) and [accounting policy](docs/architecture/ACCOUNTING_POLICY.md).

## Run the local demo

Requires **Java 21**, **Node 24.15+**, npm, Make and Docker with Compose. The Maven Wrapper downloads Maven 3.9.11. All default endpoints bind to loopback and use synthetic data.

```sh
make setup
make infra
docker compose --profile app up -d --build --wait
make frontend
```

Open **http://127.0.0.1:5173**, register a merchant, create an INR order and complete hosted checkout with a synthetic UPI or card instrument. For the most revealing failure case, choose **lost confirmation**: the provider records a debit while the gateway shows `UNKNOWN`; use **Recheck original provider** and inspect the single capture journal in Payments. The [12-minute walkthrough](docs/DEMO.md) covers refunds, reconciliation and the reliability lab. `make stop` stops services while retaining local database volumes.

## Verify

```sh
make test-integration     # Java unit, property and Testcontainers integration tests
make test                 # Java unit tests plus frontend typecheck, lint and build
make test-e2e             # Playwright merchant journey against the running stack
make experiment           # isolated fault scenarios; requires Docker
python3 scripts/check-financial-invariants.py --quiescent
```

The browser test starts its own Vite server if needed. Pause writes before running the cross-database checker; it cannot take one atomic snapshot across gateway and provider databases. [Phase-by-phase verification](PROJECT_STATUS.md), [raw benchmark context](docs/benchmarks/PHASE8.md), and the [CI workflow](.github/workflows/ci.yml) document what each result covers.

## Scope and documentation

**Portfolio status:** complete as a reproducible local project with public GitHub CI. This is not a production payment service or live cloud deployment. Positive merchant credit limits, correction approvals, provider database privilege separation, host-level webhook egress controls and a fresh resolved dependency advisory review remain open. Image scanning has a narrowly documented [Tomcat clustering exception](SECURITY.md). See [project status](PROJECT_STATUS.md) and [security limits](SECURITY.md) before making broader claims.

[Demo guide](docs/DEMO.md) · [Portfolio walkthrough](docs/PORTFOLIO.md) · [Engineering decisions](docs/architecture/DECISIONS.md) · [API contract](docs/api/openapi.json) · [Deployment plan](docs/deployment/README.md) · [Interview guide](docs/INTERVIEW.md) · [Master specification](docs/MASTER_SPECIFICATION.md)
