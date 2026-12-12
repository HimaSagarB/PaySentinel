# PaySentinel project status

Updated: 2026-12-12. Authoritative scope: [master specification](docs/MASTER_SPECIFICATION.md).

## Current phase

**The public GitHub portfolio and local synthetic demo are complete.** Phases 0 through 8 meet their documented local acceptance criteria, and the Phase 9 GitHub CI, diagrams, demo guide and deployment preparation are verified. The broader master specification and a public deployment remain unfinished; see the limitations and gates below.

## Milestones and outstanding scope

| Phase | Status | Scope / acceptance gate |
| --- | --- | --- |
| 0 Foundation | Complete | Design, accounting, state model, schema, tooling, Compose, startup and initial tests |
| 1 Merchant/payment foundation | Complete | Registration/login, roles, API keys/rotation/revocation, checkout sessions, orders, hosted checkout, merchant demo, independent persistent Provider Alpha, basic authorization/capture |
| 2 Financial correctness | Complete | Durable payment idempotency, double-entry capture ledger and restricted posting/immutability, atomic capture/outbox, state/history constraints, independent invariant checker, 1,000 concurrent duplicate requests |
| 3 Financial lifecycle | Acceptance complete | Full/partial refunds and reservations, remittance, funded settlements, CSV reports, reconciliation/investigations. Configurable daily/weekly/manual schedules are implemented; positive credit limits remain an enhancement. |
| 4 Distributed reliability | Acceptance complete | Outbox publisher, Kafka, consumer deduplication, recovery leases, signed webhooks, retries/backoff/dead letters, merchant receiver deduplication |
| 5 Advanced infrastructure | Acceptance complete | Alpha/Beta/Gamma, deterministic provider failures, health-aware/static/round-robin routing, circuit breakers/bulkheads, Lua limits and outage policy, risk/review workflow |
| 6 Reliability laboratory | Acceptance complete | All 15 required scenarios plus network interruption and differential reference, isolated runs, independent 12-invariant verification, bounded controls, reports/replay |
| 7 Interfaces/observability | Acceptance complete | Tenant-scoped overview, payments search/export/trace, finance and engineering controls, bounded lab interface, role visibility, Prometheus, six Grafana dashboards and distributed tracing |
| 8 Hardening/benchmarks | Local acceptance complete | Security/tenant regression, seeded jqwik properties, Playwright merchant journey, npm/OSV dependency review, bounded k6 workloads, raw results and bottleneck analysis. Public deployment blockers remain. |
| 9 Deployment/portfolio | Portfolio complete; live deployment pending | GitHub CI passes backend, frontend, browser and critical image scans; supported Spring upgrade, DNS-pinned webhooks, HTTPS image/Compose configuration, diagrams, demo and interview guide are prepared. Fresh resolved dependency review and live-host validation remain. |

All detailed requirements in master specification sections 9–53 remain applicable. This table groups them; it does not defer or remove them from scope. P2 enhancements remain pending after P0/P1. Paid cloud resources require explicit approval under the specification.

## Implemented foundation

- Preserved complete master specification and established monorepo locations.
- Java 21/Maven toolchain, Spring Boot dependency management and Maven Wrapper.
- Core service with deny-by-default security and database-aware readiness.
- Flyway V1: merchants, orders, payments, attempts, history, idempotency records, outbox.
- Merchant/order foreign keys, amount/status bounds, unique references, uncertain-attempt blocking.
- Money and payment state primitives with unit tests.
- Real PostgreSQL Testcontainers migration/constraint/readiness tests.
- React/TypeScript/Vite/Tailwind UI reporting real service readiness, accessible loading/error/retry states.
- Docker Compose PostgreSQL/Redis; optional core container build; Make targets.
- Architecture/accounting/schema/decision/security/learning documentation.

## Implemented Phase 1

- Merchant registration/login/profile, hashed sessions, short access lifetime and rotating absolute-deadline refresh, logout, CSRF and atomic authentication limits.
- Browser-only API-key management with hashed storage and one-time secrets; merchant API-key access to tenant-scoped operations.
- Roles/memberships, public registration limited to MERCHANT, backend tenant/role checks, no public role assignment.
- Durable order-create idempotency, order creation/list/get/cancel, expiry enforcement and scoped checkout sessions.
- Real merchant Orders / Payments / API Keys interfaces, validated forms, pagination and persisted payment timelines.
- Hosted synthetic UPI/card checkout: success, definitive decline, UNKNOWN and safe original-provider recheck.
- Independent Provider Alpha process/database, stable provider keys, durable debit records and post-commit lost-confirmation behavior.
- Short payment reservations and versioned transitions, protected financial identity, append-only history/audit.
- Restricted gateway runtime / separate migration role; V3 removes runtime migration metadata access and history mutation privileges.
- Independent Node merchant storefront with server-held API key, SQLite purchases and live status synchronization. Signed webhook reception/deduplication is explicitly Phase 4.
- Controlled opt-in demo seed, OpenAPI JSON and merchant integration documentation.

Capture ledger posting and durable outbox storage are implemented in Phase 2. Outbox **publication** remains Phase 4. No static chart, fake transaction or benchmark result is presented as evidence.

## Implemented Phase 2

- V4/V5 current-book schema: fee snapshots, merchant accounts, positive balanced capture entries, immutable posted journals, balance projections and deferred payment/history/journal/outbox bundle checks.
- Payment-scoped durable idempotency keys with content conflict detection, terminal safe-response replay, logical-payment aliasing and stable provider operation recovery after a dispatch lease expires.
- Atomic confirmed capture, paid order, journal/projection posting, durable outbox event and key completion. A provider debit with a failed gateway commit remains repairable by original-provider recheck.
- Tenant-scoped ledger accounts, balances, journals/entries and read-only invariants in the API and merchant UI. Provider evidence is explicitly INCONCLUSIVE in that API; the independent checker compares two databases.
- Existing Phase 1 captures are labeled accounting_version 0 and excluded rather than given invented journals.

## Implemented Phase 3

- V6/V7 financial lifecycle and reconciliation schema; typed, restricted journal posting for refund reservation/success/release, remittance and settlement reservation/completion/release.
- Partial/full refund capacity checks under merchant locks, provider stable refund identity and independent customer credit evidence; failed/unknown outcomes release or retain reservations correctly.
- Provider remittance, cash-funded merchant payout batches with constituent remittance allocations, stable payout identity, idempotency and separate provider merchant credits. Manual finance/engineering operations and CSV export.
- Provider report fetch or CSV import with checksum deduplication, report row evidence, comparison runs, classified discrepancy cases, investigation history and audited resolution.
- Merchant refund/settlement pages and finance operations page; backend role enforcement. Gateway and independent two-database invariant checks cover the new lifecycle.

## Implemented Phase 4

- V8 reliability schema and Kafka topic: leased outbox publisher, bounded retries/dead letters, idempotent consumer markers and transactional webhook delivery creation.
- Background provider rechecks for uncertain/stale payment, refund, remittance and payout operations with durable jobs, leases, attempt history, escalation and tenant-scoped engineering inspection.
- AES-GCM encrypted one-time webhook secrets, HMAC-SHA256 signed event envelopes, endpoint subscriptions, delivery retry/Retry-After/dead-letter/replay, merchant UI and sample Node receiver with constant-time verification and SQLite event-ID deduplication.
- Merchant webhook and engineering reliability pages, plus a local Kafka broker in Compose. Public webhook egress still requires network policy to close a DNS rebinding gap.

## Verification evidence

- Java 21 toolchain downloaded locally; host Java 26 is not used.
- Docker Desktop started; PostgreSQL and Redis Compose services healthy.
- Initial unit tests: 12 passed, 0 failed, 0 skipped.
- PostgreSQL Testcontainers integration tests: 5 passed, 0 failed, 0 skipped.
- Packaged backend started; persistent database migrated to V1; HTTP readiness UP.
- Frontend typecheck, lint and production build passed; Vite started.
- Browser smoke check: real readiness shown; refresh worked; no recorded console errors/warnings.
- Docker Compose config validated; backend image build passed.
- Full scope and limits of this evidence: [Phase 0 verification](docs/verification/PHASE0.md).

## Phase 1 verification evidence

- 30 backend tests passed: 12 unit, 5 foundation integration, 13 Phase 1 integration; zero failures/errors/skips.
- Phase 1 integration uses two independent PostgreSQL databases, separate provider HTTP context and restricted gateway runtime credentials.
- Eight simultaneous checkout requests produced one logical payment and one provider debit in the tested run.
- Live independent-merchant HTTP smoke test passed.
- Browser sign-out/sign-in, order creation, hosted checkout, UNKNOWN → CAPTURED recheck and persisted timeline passed.
- Frontend typecheck, zero-warning lint and production build passed.
- Provider and gateway Docker image builds passed.
- Live gateway restarted successfully with V1/V2/V3 applied; readiness returned UP.
- Repeated runtime-role provisioning preserved denied migration-table SELECT and denied history UPDATE privileges.
- Static OpenAPI JSON parsed and all schema references resolved; no external schema validator was run.
- [Detailed Phase 1 evidence and limits](docs/verification/PHASE1.md).

## Phase 2 verification evidence

- 38 backend tests passed: 12 unit and 26 isolated PostgreSQL/provider integration, zero failures/errors/skips.
- A 1,000-request concurrent in-process MockMvc storm observed one payment, provider debit, journal, capture event and payment key. This is correctness evidence, not a network throughput benchmark.
- Injected outbox failure rolled back the gateway bundle after provider debit; original-provider recheck posted it once. Fee edges and cumulative projections passed; deliberate owner projection corruption was detected.
- Live synthetic merchant HTTP smoke, browser checkout/ledger drill-down and quiescent independent two-database checker passed. Final checker report: [machine-readable evidence](docs/verification/phase2-local-check.json).
- Frontend typecheck/lint/build, backend package and gateway container build passed. Gateway V4/V5 migrations and repeat restricted-role provisioning passed; live readiness UP.
- [Detailed Phase 2 evidence and limits](docs/verification/PHASE2.md).

## Phase 3 verification evidence

- 42 backend tests passed: 12 unit, 5 foundation integration and 25 payment/lifecycle integration, zero failures/errors/skips. Frontend lint and production build passed.
- Live synthetic checkout, partial refund, provider remittance, merchant payout and reconciliation fetch/run passed on the migrated V7/V2 local services with zero discrepancies.
- The quiescent independent two-database checker passed all 13 applicable checks, including refund bounds/journals, remittance journals, settlement funding/journals and matching provider lifecycle credits. [Machine-readable evidence](docs/verification/phase3-local-check.json).
- [Detailed Phase 3 evidence and limits](docs/verification/PHASE3.md).

## Phase 4 verification evidence

- 45 backend tests passed: 12 unit and 33 isolated PostgreSQL/Kafka/provider integration, zero failures/errors/skips. Frontend typecheck, lint and build passed.
- Live UNKNOWN recovery, Kafka stop/restart after capture commit, signed webhook retry and sample merchant receiver outage/deduplication experiments passed.
- The quiescent independent checker passed all 17 applicable financial and reliability checks. [Machine-readable result](docs/verification/phase4-local-check.json) and [detailed evidence](docs/verification/PHASE4.md).

## Phase 5 verification evidence

- 48 backend tests passed: 12 unit, 5 foundation, 2 reliability and 29 payment/lifecycle integration tests; zero failures or errors. The Phase 5 cases cover three independent provider databases, UNKNOWN provider stickiness, approved risk review and atomic Redis velocity limiting.
- Local Alpha/Beta/Gamma/gateway health endpoints returned UP, and live checkout smoke passed. The independent checker passed all 17 applicable checks across gateway and three provider databases. [Machine-readable evidence](docs/verification/phase5-local-check.json) and [verification notes](docs/verification/PHASE5.md).
- Frontend zero-warning lint and production build passed.

## Phase 6 verification evidence

- All 17 isolated laboratory scenarios passed with no startup or cleanup errors. [Run index](experiments/reports/20261209T084016Z-efcc6eb3-index.json) and [verification notes](docs/verification/PHASE6.md).
- The 1,000-request socket-level duplicate storm accepted all requests with one logical capture, debit and journal posting. The defective reference demonstrated duplicate debits, over-refunding and missing outbox delivery under the same fault workload.
- Backend `mvn verify` passed: 48 tests, zero failures or errors. The laboratory and backend tests use synthetic money and local containers.

## Phase 7 verification evidence

- Backend `mvn verify` passed: 50 tests (13 unit, 37 integration), zero failures or errors. A focused integration case verifies overview tenant isolation and persisted trace context.
- Frontend typecheck/build and zero-warning lint passed. Compose application and monitor profile configuration validated.
- Local Prometheus target was UP, authenticated business metrics were exposed, six Grafana dashboards were provisioned, Tempo readiness passed, and merchant overview/payment inspector were checked with live synthetic data.
- The [Phase 7 verification notes](docs/verification/PHASE7.md) describe local monitoring and the limits of the evidence.

## Phase 8 verification evidence

- Backend `mvn verify`: 52 tests (15 unit/property and 37 Testcontainers integration) passed. Two seeded jqwik properties each generated 1,000 examples. Playwright's merchant order, checkout, refund and ledger journey passed on the patched local containers. Frontend build/lint passed.
- The resolved Maven advisory inventory fell from 40 initial matches to three Spring Framework 6.2 matches in each backend service after patch-level overrides. Frontend `npm audit` found zero advisories. The remaining matches and contextual limits are recorded in [Phase 8 notes](docs/verification/PHASE8.md).
- Four bounded local k6 runs, raw output, a duplicate-request timeout observation and the first measured throughput/latency bottleneck are recorded in the [benchmark report](docs/benchmarks/PHASE8.md). The independent checker passed all 19 applicable financial checks after load.

## Known limitations

Positive merchant credit/prefund limits and compensating correction approvals remain outstanding Phase 3 enhancements. Application-level DNS pinning and the Spring 4.2/Framework 7.1 migration passed local tests; host egress policy, a fresh resolved dependency scan and cloud validation still block public deployment. The provider and gateway databases do not share an atomic snapshot; independent provider checks require quiescent writes. The 1,000-request laboratory storm is a local socket-level correctness workload, not a production capacity benchmark. Phase 1 captures are excluded from the current book. Provider schema/runtime role separation is pending. Browser automation covers one merchant journey; full role-based E2E, responsive and sustained-load coverage remain unverified. Critical-severity CI image scans pass with the documented [Tomcat cluster exception](SECURITY.md); this does not certify production security. Cloud deployment, password reset/email verification and Swagger UI are pending. Expired auth-session and rate-counter cleanup is implemented and verified locally.

## Architectural decisions

See [ADR 0001](docs/adr/0001-foundation.md), [accounting policy](docs/architecture/ACCOUNTING_POLICY.md) and [foundation architecture](docs/architecture/FOUNDATION.md). PostgreSQL is authoritative; networks sit outside locking transactions; UNKNOWN is preserved; fees are non-refundable; insufficient merchant payable requires explicit funded receivable or rejection.

## Next steps

The [GitHub CI run](https://github.com/HimaSagarB/PaySentinel/actions/runs/48998741309) passed all four jobs. Keep the prepared live deployment plan optional until a no-cost or approved hosting path and host egress review are available. Complete the remaining Phase 3 enhancements before claiming the broader master specification is finished.

## Phase 9 preparation evidence

The [CI workflow](.github/workflows/ci.yml), [architecture diagrams](docs/architecture/DIAGRAMS.md), [decision matrix](docs/architecture/DECISIONS.md), [demo guide](docs/DEMO.md), [interview guide](docs/INTERVIEW.md), [browser screenshots](docs/images/) and [deployment runbook](docs/deployment/README.md) are in the public repository. GitHub Actions passed backend, frontend, browser and image jobs. Cloud backups, public HTTPS and live deployment have not been verified; [Phase 9 verification](docs/verification/PHASE9.md) tracks those gates.

## Phase 9 security and packaging update

Spring Boot 4.2 / Framework 7.1 migration and auth retention passed **56 backend tests** (17 unit/property, 39 integration). Webhook connections now pin validated DNS addresses and focused security tests passed. The Caddy frontend image and all backend images built; the cloud Compose configuration exposes only ports 80/443. The upgraded local and GitHub CI browser journeys passed, and the independent checker passed all 19 applicable checks. Four local database archives passed checksum/structure checks and a disposable restore drill. See [Phase 9 verification](docs/verification/PHASE9.md). A fresh OSV inventory check was rejected by automatic approval review when the project was private; no new resolved dependency advisory result is claimed. Cloud resources have not been created.
