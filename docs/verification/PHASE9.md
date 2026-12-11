# Phase 9 preparation verification — 2026-12-11

## Verified locally

- GitHub Actions workflow for backend `verify`, frontend typecheck/lint/build/audit, Playwright browser flow and Compose image build. Dependabot tracks Maven, npm and Actions. The workflow has **not run on GitHub** because the repository push is deferred.
- Real browser screenshots from the synthetic merchant flow; `CAPTURE_PORTFOLIO=1 npm run test:e2e --prefix frontend` refreshes them. The final capture rerun passed (1 Playwright test, 5.5 seconds) after allowing the local dev server to bind its loopback port. The inspector image was visually checked and shows published outbox events.
- Architecture diagrams, 16 engineering decisions, a 50-question implementation-specific interview guide, step-by-step demo and cloud operating plan.
- Spring Boot 4.2.0 / Spring Framework 7.1.0 migration passes 17 unit/property and 39 Docker-backed integration tests: 56 total, zero failures/errors. The integration suite includes the 1,000-request duplicate case and Kafka/webhook recovery. Two focused tests cover private/metadata address rejection and pinned DNS resolution.
- Webhook delivery now resolves/validates each target once, pins the HTTP client to those addresses, preserves TLS hostname validation, and disables redirects and automatic transport retries. Local signed-webhook retry integration passed.
- Frontend lint and production build passed; the portfolio browser capture and a fresh live Playwright merchant journey passed against rebuilt Spring Boot 4.2 containers, including the V11 settlement-schedule migration. All four backend images and the Caddy frontend image built locally. The deployment Compose configuration validated with only 80/443 published; Caddy validated its HTTPS configuration.
- The quiescent independent checker passed all 19 applicable financial/reliability checks on the upgraded local stack, including 14,004 capture allocations and provider debit matches. [Machine-readable result](phase9-local-check.json). The gateway/provider snapshots are separate, so writes must be quiescent.
- Read-only backups of all four local PostgreSQL databases were created, checksums and archive structure verified, and all four archives restored successfully into a disposable PostgreSQL container (50 gateway tables, 9 per provider). This tests archive restoration, not a cloud RPO/RTO or cross-database point-in-time guarantee.
- GitHub CI now includes critical-severity scans of both backend images. Image scan execution awaits GitHub CI.
- Expired authentication sessions and rate-limit counters are pruned in bounded hourly batches. A database-backed retention test passed.
- Daily/weekly/manual settlement scheduling has durable configuration and run records, a finance-gated API, and a finance UI. The scheduler pays only funded merchant balances and is disabled by default outside the supplied Compose/Make profiles. The 56-test backend suite includes a funded, once-only schedule integration case.

## Outstanding acceptance gates

- Execute CI on GitHub after the agreed final push; confirm action versions and runner behavior.
- Run fresh dependency and image advisory scans. An automatic approval review rejected sending this private repository’s resolved dependency inventory to OSV; no Phase 9 OSV result is claimed. The Spring 6.2 matches are absent by version after the supported Framework 7 migration, but the new graph may contain other advisories.
- Validate outbound firewall restrictions and TLS/DNS behavior on the actual VM. Application-level DNS pinning is tested locally; host/container network egress policy is still required for public exposure.
- Obtain explicit approval before paid cloud resources; deploy the prepared HTTPS/private Compose configuration, provision secrets and roles, configure off-VM backups and budget alerts, perform a restore drill, and test public access controls. No cloud deployment or production availability is claimed.
- Complete deferred Phase 3 enhancements if claiming the entire master specification rather than Phase 9 preparation.
