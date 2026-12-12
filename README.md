# PaySentinel

**Engineering financial correctness when distributed systems fail.**

A simulated payment infrastructure and financial consistency research project. All money, products, instruments and provider debits are synthetic. Never submit real banking credentials.

**Start here:** [Portfolio walkthrough](docs/PORTFOLIO.md) · [Live demo guide](docs/DEMO.md) · [Architecture diagrams](docs/architecture/DIAGRAMS.md) · [Engineering decisions](docs/architecture/DECISIONS.md) · [Phase-by-phase evidence](PROJECT_STATUS.md) · [Security and limits](SECURITY.md) · [API specification](docs/api/openapi.json)

## Current implementation — locally verified portfolio project

- Merchant registration, BCrypt passwords, short-lived cookie authentication, persistent hashed sessions, rotating refresh tokens, logout and CSRF protection.
- Merchant-scoped API keys: one-time secret display, hash storage, rotation and revocation. Keys cannot create more credentials.
- INR orders with durable order-creation idempotency, list pagination, cancellation and expiring checkout sessions.
- Hosted checkout using predefined UPI/card instruments; success, definitive decline and lost-confirmation scenarios.
- Independently running Provider Alpha, Beta and Gamma, each with its own PostgreSQL database and durable authorization/debit records.
- Short transaction boundaries, order locking, chargeable-payment uniqueness, explicit UNKNOWN outcomes, safe manual original-provider recheck, append-only state history and audit records.
- Working merchant Orders / Payments / API Keys screens and an independent sample merchant storefront.
- Durable payment-scoped idempotency keys, stable provider retries, and a 1,000-request duplicate-submission integration case.
- Atomic capture, double-entry journal, snapshotted fee, account projections and durable capture outbox event under restricted posting privileges.
- Merchant ledger explorer and read-only invariant summary; independent checker reads both PostgreSQL databases.
- Partial/full refunds, provider remittance, funded merchant payouts with configurable daily/weekly/manual schedules, reconciliation imports/fetch/runs and audited investigation cases.
- Merchant refund/settlement pages and a finance operations page.
- Kafka-backed transactional outbox publication, idempotent consumer, durable uncertain-operation recovery and signed webhook delivery with retries/dead letters.
- Webhook management and engineering reliability pages; independent Node merchant receiver with HMAC verification and event-ID deduplication.
- Per-merchant static, round-robin and health-aware provider routing, durable decision explanations, separate circuit breakers/bulkheads, and original-provider recovery.
- Redis Lua atomic velocity limits plus configurable risk policies and audited finance/engineering review approvals.
- Tenant-scoped merchant overview, payment search/CSV export and transaction inspector; finance, engineering and auditor views with role-gated actions.
- Isolated reliability lab reports and bounded host-only scenario controls. Containerized core serves reports read-only.
- Authenticated Prometheus metrics, six provisioned Grafana dashboards and OpenTelemetry tracing with durable outbox context propagation.
- Seeded jqwik properties, Playwright merchant journey, dependency advisory review and bounded k6 measurements with preserved raw results.

The [reliability laboratory](docs/verification/PHASE6.md) runs 17 isolated fault scenarios, an independent invariant checker and a deliberately defective comparison. Run `make experiment` with Docker available. For local monitoring, run `make observability` and `make frontend`; see the [Phase 7 guide](docs/verification/PHASE7.md). The [Phase 8 benchmark](docs/benchmarks/PHASE8.md) records measured local results and limits. **Positive merchant credit limits, host-level webhook egress controls, a fresh resolved dependency scan and an optional live deployment remain outstanding.** Current-book captures are accounted; earlier Phase 1 captures are explicitly excluded from current-book balances. The [project tracker](PROJECT_STATUS.md) preserves later milestones and the [master specification](docs/MASTER_SPECIFICATION.md) remains authoritative.

![Synthetic merchant overview](docs/images/merchant-overview.png)

The [transaction inspector screenshot](docs/images/payment-inspector.png) shows the payment evidence and ledger in the actual browser flow. Screenshots use synthetic test data.

## Prerequisites

Java **21**, Node **24.15+** (the sample merchant uses Node's SQLite module), npm, Make and running Docker Desktop / Docker Engine with Compose. Maven **3.9.11** is downloaded by the included Wrapper. Core/frontend alone support Node 22.12+, but use the checked-in `.node-version` for the complete project.

`./scripts/mvn.sh` respects JAVA_HOME or detects a project-local Java 21 under ignored `.tools/`. Other developers should install Java 21. No tools are installed globally.

## Local start

```sh
make setup
make infra        # PostgreSQL, Redis, three independent provider DBs, Kafka; provision runtime role
make build        # package both executable Spring services
# Terminal 1
make provider
# Terminal 2
make provider-beta
# Terminal 3
make provider-gamma
# Terminal 4
make backend
# Terminal 5
make frontend
```

Open [merchant workspace](http://127.0.0.1:5173/). Create an account with a synthetic business and a unique project password, then create an order and open checkout. Use the same hostname consistently (127.0.0.1), because host-scoped cookies are not shared with localhost.

The UI defaults to synthetic successful UPI/card instruments. The lost-confirmation instrument records a provider debit, returns unavailable confirmation, and leaves the gateway UNKNOWN. Use **Recheck original provider**, then inspect the persisted payment timeline and posted ledger. Checkout retries reuse the original payment idempotency key.

Alternatively, opt in to a demo account seed:

```sh
# Choose your own synthetic password; no default account is created automatically.
export PAYSENTINEL_DEMO_PASSWORD='your-unique-synthetic-password'
python3 scripts/seed-demo.py
```

The default seed email is demo@paysentinel.test; PAYSENTINEL_DEMO_EMAIL overrides it. The seed uses public CSRF-protected registration/login and never resets an existing account's password. Create your own account for normal development.

## Independent merchant storefront

In the merchant UI, create an API key and save its one-time secret. Start the independent server:

```sh
export MERCHANT_API_KEY='ps_test_replace_with_your_generated_key'
export PAYSENTINEL_WEBHOOK_SECRET='one_time_signing_secret_from_webhook_setup'
node merchant-demo/server.mjs
```

Open [demo merchant](http://127.0.0.1:4173/). Its server calls PaySentinel using the API key, persists purchases in SQLite, and opens hosted checkout. Register `http://127.0.0.1:4173/webhooks/paysentinel` for `payment.captured` in the merchant Webhooks page and copy its one-time secret into the server environment. Signed delivery updates the local receipt; GET /orders remains a fallback. Browser code never receives the API key or signing secret. See [merchant demo](merchant-demo/README.md).

## Verification

```sh
make test                 # unit tests; frontend typecheck, lint (zero warnings), build
make test-integration     # unit + real PostgreSQL/provider HTTP integration tests
make test-e2e             # Playwright merchant journey; requires the local stack
make benchmark            # bounded k6 workloads; requires the local stack
python3 tests/integration/phase1-smoke.py  # requires live core + provider, starts its own sample merchant
python3 tests/integration/phase3-smoke.py  # synthetic refund/remittance/payout/reconciliation; grants FINANCE to test merchant
python3 tests/integration/phase4-smoke.py  # synthetic Kafka outage, recovery and signed webhook retry
python3 tests/integration/phase4-merchant-demo-smoke.py  # sample merchant receiver outage and dedup
python3 scripts/check-financial-invariants.py --quiescent  # pause writes first; reads both databases
```

The current suite has **17 unit/property + 39 integration tests**: 56 passed on Spring Boot 4.2.0. Tests use separate disposable PostgreSQL containers for the gateway and provider. The suite covers financial correctness, tenant scoping, reliability and trace context. The 1,000 simultaneous in-process checkout test and local socket-level laboratory storm are correctness workloads, not production capacity benchmarks. [Phase 8 evidence](docs/verification/PHASE8.md) records the scope and limits.

## Ports and configuration

| Component | Local address |
| --- | --- |
| Frontend / checkout | 127.0.0.1:5173 |
| Gateway API | 127.0.0.1:8080 |
| Provider Alpha HTTP | 127.0.0.1:8081 |
| Gateway PostgreSQL | 127.0.0.1:54329 |
| Provider PostgreSQL | 127.0.0.1:54330 |
| Redis, auxiliary only | 127.0.0.1:63799 |
| Kafka host listener | 127.0.0.1:9094 |
| Optional merchant storefront | 127.0.0.1:4173 |
| Grafana (monitor profile) | 127.0.0.1:3000 |
| Prometheus (monitor profile) | 127.0.0.1:9090 |
| Tempo (monitor profile) | 127.0.0.1:3200 |

`.env` configures Compose; Spring does not automatically load it. Local defaults match `.env.example`. If changing credentials, export the matching values for host processes too. Gateway runtime uses paysentinel_app / local-app-only; Flyway uses paysentinel_migrator / local-migration-only via make backend. Provider DB uses provider_alpha / local-provider-only, in an entirely separate PostgreSQL service. These are labeled local synthetic defaults.

`make infra` provisions the gateway application role without DDL or migration-table access. Existing role passwords are preserved; changing the configured password alone does not rotate an existing database role. The script re-revokes direct ledger DML after default grants; only typed, controlled journal functions can post. Provider-side privilege hardening remains pending.

Manual backend start without Make:

```sh
SPRING_FLYWAY_USER=paysentinel_migrator \
SPRING_FLYWAY_PASSWORD=local-migration-only \
RELIABILITY_ENABLED=true WEBHOOK_ALLOW_LOOPBACK=true \
./scripts/java.sh -jar backend/payment-core/target/payment-core-0.1.0-SNAPSHOT.jar
```

For an optional container build, run make infra first to provision the role, then `docker compose --profile app up -d --build`. Stop host backend/provider processes first to avoid port conflicts. The frontend still runs with make frontend. Docker image builds are supported; the [deployment runbook](docs/deployment/README.md) describes the unexecuted cloud plan and public security gates.

`make stop` retains database volumes. Deliberately running `docker compose down --volumes` deletes this project's local synthetic databases/cache; never use that as ordinary setup.

## Architecture and documentation

```mermaid
flowchart LR
    UI[Merchant UI and scoped checkout] --> API[Payment core]
    STORE[Independent merchant server] -->|Hashed API-key authentication| API
    STORE --> SD[(Merchant SQLite)]
    API --> DB[(Gateway PostgreSQL)]
    API -->|Service-token HTTP, outside DB locks| ALPHA[Provider Alpha]
    ALPHA --> PD[(Independent provider PostgreSQL)]
```

[Phase 4 design](docs/architecture/PHASE4.md) · [Phase 4 API](docs/api/PHASE4.md) · [OpenAPI JSON](docs/api/openapi.json) · [accounting policy](docs/architecture/ACCOUNTING_POLICY.md) · [learning notes](docs/LEARNING.md) · [security](SECURITY.md).

No Swagger UI or live cloud deployment is claimed. Local synthetic network measurements and their limits are in the [benchmark report](docs/benchmarks/PHASE8.md). The [interview guide](docs/INTERVIEW.md) maps engineering choices to observed evidence. Historical Phase 0/1 documents retain their original implementation snapshots; Phase 4 documentation describes the current reliability flow.
