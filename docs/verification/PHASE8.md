# Phase 8 hardening and benchmarking

## Automated evidence

- Backend `./scripts/mvn.sh -B -ntp verify`: 15 unit/property tests and 37 Testcontainers integration tests passed. The two jqwik properties use recorded seeds and 1,000 generated examples each to check minor-unit arithmetic and fee/net conservation.
- Playwright Chromium: merchant registration, order creation, hosted checkout, captured payment inspection, partial refund and ledger navigation passed against the running local stack. Use `make test-e2e`; Docker-backed services must already be healthy.
- Frontend typecheck/build and zero-warning lint passed. `npm audit` reported zero advisories for its resolved lockfile; [raw result](../benchmarks/raw/npm-audit.json).
- Security regression cases in the backend suite cover CSRF/unauthenticated requests, expired and revoked sessions, API-key rotation and revocation, cross-merchant order/payment access, role denial and authentication rate limiting. Earlier reliability tests cover signed webhook tampering and duplicate delivery. The engineering lab API rejects merchant access.
- The independent two-database checker passed all 19 applicable checks after the local load runs stopped: [raw result](../benchmarks/raw/financial-invariants.json).

## Dependency review

The resolved gateway and provider Maven graphs were queried against the [OSV batch API](https://google.github.io/osv.dev/post-v1-querybatch/). The initial gateway graph returned 40 advisory matches across 186 packages. Patch-level overrides for Jackson, Tomcat, Netty, OpenTelemetry, PostgreSQL JDBC, Log4j, LZ4, Snappy and test-only Commons libraries reduced the gateway graph to **three matches across 187 packages**; the provider graph also has **three matches across 59 packages**. The final gateway suite passed with these versions. [Initial matches](../benchmarks/raw/maven-advisories-before.json), [gateway final matches](../benchmarks/raw/maven-advisories.json), [provider final matches](../benchmarks/raw/provider-advisories.json), and [advisory detail snapshot](../benchmarks/raw/maven-advisory-details.json) are preserved.

The remaining matches are `spring-web` and `spring-webmvc` on Spring Framework 6.2.19. They concern `EscapedErrors`, SSE fragment rendering and `XsltView`; PaySentinel does not intentionally use those features, but classpath presence and non-use alone do not prove safety. The OSV records list fixes in the Spring Framework 7 line. A supported Spring Boot / Framework major-version migration or supported backport must be validated before public deployment. OSV matching is an advisory inventory, not an exploitability assessment or container-image scan.

## Load evidence

The [benchmark methodology, raw k6 output and bottleneck report](../benchmarks/PHASE8.md) show bounded local status-read, duplicate replay and unique-payment workloads. A first database-connection-pool queue appeared at 50 clients. These are short synthetic measurements, not a production capacity claim. The initial run and the repeat were conducted locally; the final comparable 10/50-client runs were sequential.

## Known gaps

Public webhook egress policy/DNS rebinding defense, supported Spring upgrade, provider database role separation, session/counter retention, password reset, email verification, cloud HTTPS and image scanning remain open. Playwright covers one merchant journey; reconciliation, engineer lab execution and multi-browser/responsive behavior still rely on API/integration checks or manual smoke rather than dedicated browser automation. The 10-second load windows do not establish sustained throughput or recovery under degradation. [Security notes](../../SECURITY.md) and [project status](../../PROJECT_STATUS.md) track these limits.
