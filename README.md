# Paytm करो · Paytm Karo

**Money Home demo:** [Walkthrough and AI/ACID explanation](docs/hackathon/MONEY_HOME.md). Run the frontend and open `/money-demo` to explore synthetic spending, goals and family sharing.


An independent hackathon concept inspired by Paytm. All transactions and weekly notifications are simulated. The repository and internal service identifiers retain the original PaySentinel name.

**PaytmKaro finale** — [Case study and results](docs/hackathon/FINALE.md) · [Demo scripts](docs/hackathon/SHOW.md)

For the standalone synthetic lab run **npm ci** followed by **npm run offline** in frontend. Open dist/PaytmKaro.html locally. For persisted checkout follow the full-stack instructions below. Open Intelligence for recovery metrics. Only FINANCE users can review cases. The CI history below describes the original platform.

[![PaySentinel CI](https://github.com/HimaSagarB/PaySentinel/actions/workflows/ci.yml/badge.svg)](https://github.com/HimaSagarB/PaySentinel/actions/workflows/ci.yml)

**Fault-tolerant payment infrastructure with a verifiable financial record.** Paytm Karo is a local, synthetic payment platform that keeps one logical payment and one balanced ledger posting when requests repeat, providers time out, or workers restart. It is built as an engineering portfolio project; no real money or payment credentials are involved.

![Merchant overview with synthetic transactions](docs/images/merchant-overview.png)

[Explore the demo](docs/DEMO.md) · [Architecture](docs/architecture/DIAGRAMS.md) · [Payment inspector](docs/images/payment-inspector.png) · [Verification evidence](PROJECT_STATUS.md)

**Stack:** Java 21 / Spring Boot 4.2, PostgreSQL 17, Kafka, Redis, React / TypeScript, Docker Compose; JUnit, Testcontainers, jqwik and Playwright for verification; Prometheus, Grafana and Tempo for local observability.

## What it demonstrates

| Challenge | Implemented approach |
| --- | --- |
| Duplicate checkout requests | Durable, payment-scoped idempotency and stable provider operation keys; a 1,000-request correctness test observed one payment, debit and capture journal. |
| Lost provider confirmation | Preserve `UNKNOWN`, then query the original provider and operation before posting the result. |
| Financial consistency | Atomic payment state, double-entry capture journal and outbox write; restricted, immutable posted entries and an independent invariant checker. |
| Worker and network failures | Leased recovery, Kafka-backed outbox delivery, idempotent consumption and signed webhooks with retry and dead-letter handling. |
| Provider and merchant isolation | Three independent provider services and databases, tenant-scoped APIs, role-gated operations, routing controls and risk limits. |

The platform also covers partial refunds, provider remittance, funded settlements, reconciliation, a merchant storefront, and merchant/finance/engineering views. [The portfolio walkthrough](docs/PORTFOLIO.md) connects those flows to the implementation and evidence.

**Evidence:** [GitHub CI](https://github.com/HimaSagarB/PaySentinel/actions) passed backend, frontend, browser checkout and critical-severity image scans. The backend suite passed **56 tests**; the [reliability lab](docs/verification/PHASE6.md) passed **17 isolated fault scenarios**. The [independent financial checker](docs/verification/PHASE9.md) passed **19 applicable checks** on a quiescent local stack. These are synthetic correctness results, not production throughput or availability claims.

## Implemented capabilities

- **Merchant and checkout:** Registration and cookie authentication with hashed sessions, rotating refresh tokens and CSRF protection; scoped API keys with one-time display, rotation and revocation; INR orders with idempotent creation; expiring hosted checkout sessions and synthetic UPI/card outcomes.
- **Payment and accounting:** Durable payment idempotency, short database transactions, explicit `UNKNOWN` outcomes, original-provider recovery, append-only state history, balanced double-entry capture journals and restricted posting. Partial/full refunds, provider remittance, funded payouts, settlement schedules and reconciliation carry their own journal and audit evidence.
- **Distributed reliability:** Three independently persisted provider simulators, health-aware/static/round-robin routing, circuit breakers and bulkheads, Redis-backed velocity limits, risk review, transactional outbox publication, Kafka consumer deduplication, recovery leases and signed webhook retries.
- **Operations and visibility:** Merchant, finance, engineering and auditor views; payment trace and CSV export; isolated fault lab; Prometheus metrics, six Grafana dashboards and OpenTelemetry traces. The separate sample merchant storefront holds its API key server-side and deduplicates signed webhook events.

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

Use `127.0.0.1` consistently for the UI and checkout because browser cookies are host-scoped. `make setup` creates an ignored `.env` with local synthetic defaults; do not commit secrets. The application containers are optional: after `make infra && make build`, run `make provider`, `make provider-beta`, `make provider-gamma`, `make backend` and `make frontend` in separate terminals. See the [demo guide](docs/DEMO.md) for the complete flow.

| Local service | Address |
| --- | --- |
| Merchant workspace and hosted checkout | `127.0.0.1:5173` |
| Gateway API | `127.0.0.1:8080` |
| Provider Alpha / Beta / Gamma | `127.0.0.1:8081` / `:8082` / `:8083` |
| Optional merchant storefront | `127.0.0.1:4173` |
| Optional Grafana / Prometheus / Tempo | `127.0.0.1:3000` / `:9090` / `:3200` |

### Independent merchant integration

Create a merchant API key and webhook endpoint in the workspace, then follow the [sample storefront setup](merchant-demo/README.md). Its Node server keeps the API key and signing secret out of the browser, stores purchases in SQLite and verifies signed `payment.captured` events. It can recover order status through the gateway API if webhook delivery is delayed.

## Verify

```sh
make test-integration     # Java unit, property and Testcontainers integration tests
make test                 # Java unit tests plus frontend typecheck, lint and build
make test-e2e             # Playwright merchant journey against the running stack
make experiment           # isolated fault scenarios; requires Docker
python3 scripts/check-financial-invariants.py --quiescent
```

The browser test starts its own Vite server if needed. Pause writes before running the cross-database checker; it cannot take one atomic snapshot across gateway and provider databases. [Phase-by-phase verification](PROJECT_STATUS.md), [raw benchmark context](docs/benchmarks/PHASE8.md), and the [CI workflow](.github/workflows/ci.yml) document what each result covers.

`make observability` starts local Prometheus, Grafana and Tempo with the app profile. `make benchmark` runs bounded local k6 workloads; the [report](docs/benchmarks/PHASE8.md) includes machine, duration, raw results and limits. The 1,000-request duplicate experiment tests financial safety under that workload; it is not a production capacity benchmark.

## Public deployment status

The repository includes a [HTTPS Compose override and deployment runbook](docs/deployment/README.md), but **no public instance has been deployed**. A paid cloud subscription is not required for this GitHub portfolio; for a live demo, you need an internet-facing host, and cloud hosting is one option. Before opening the service publicly, the runbook requires fresh resolved dependency and image review, distinct managed secrets, DNS/domain and TLS setup, private network boundaries, outbound webhook firewall validation, provider database least privilege, off-host backups with a restore drill, monitoring and a reviewed budget. The prepared single-VM plan is a demo topology, not high availability. GitHub CI builds and tests; it does not deploy.

## Scope and documentation

**Portfolio status:** complete as a reproducible local project with public GitHub CI. This is not a production payment service. Positive merchant credit limits and correction approvals remain master-specification enhancements; provider database privilege separation, host-level webhook egress controls and a fresh resolved dependency advisory review remain public-deployment work. Image scanning has a narrowly documented [Tomcat clustering exception](SECURITY.md). See [project status](PROJECT_STATUS.md) and [security limits](SECURITY.md) before making broader claims.

[Demo guide](docs/DEMO.md) · [Portfolio walkthrough](docs/PORTFOLIO.md) · [Engineering decisions](docs/architecture/DECISIONS.md) · [API contract](docs/api/openapi.json) · [Deployment plan](docs/deployment/README.md) · [Interview guide](docs/INTERVIEW.md) · [Master specification](docs/MASTER_SPECIFICATION.md)

**Hackathon proposal:** [PaySentinel AI and proposed AML architecture](docs/hackathon/PROPOSED_AI_AML.md). The AML layer is a future extension; it is not part of the verified implementation above.
