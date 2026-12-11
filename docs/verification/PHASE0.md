# Phase 0 verification — 2026-12-07

Environment: macOS ARM64; local Temurin Java 21.0.13.1; Maven Wrapper 3.9.11; Node 24.15.0; npm 11.12.1; Docker Desktop Engine 29.4.1 with approximately 8 GiB available to its VM. PostgreSQL 17.7; Redis 7.4.12. No load or reliability benchmark was run.

| Check | Executed evidence | Result |
| --- | --- | --- |
| Toolchain | Maven Enforcer Java [21,22), Maven [3.9.11,4) | Passed |
| Backend unit tests | `./scripts/mvn.sh -B -ntp verify`, Surefire | 12 tests, 0 failures/errors/skips |
| PostgreSQL integration tests | Same command, Failsafe FoundationIT, Testcontainers PostgreSQL 17.7 | 5 tests, 0 failures/errors/skips |
| Migration | Real development PostgreSQL flyway_schema_history query | V1 transaction foundation, success = true |
| Backend startup | Java 21 packaged JAR against persistent Compose PostgreSQL | Started on loopback port 8080 |
| Readiness | HTTP GET /actuator/health/readiness | HTTP success, status UP |
| Default API denial | FoundationIT GET /api/v1/payments | HTTP 403 |
| Infrastructure | `docker compose up -d --wait postgres redis` | Both healthy |
| Compose syntax | `docker compose config --quiet` | Passed |
| Container build | `docker build -f infrastructure/docker/payment-core.Dockerfile -t paysentinel/payment-core:phase0 .` | Passed, Java 21 build and non-root runtime image produced |
| Frontend typecheck | `npm run typecheck` | Passed |
| Frontend lint | `npm run lint`, ESLint 10.16.0 | Passed without warnings |
| Frontend production build | `npm run build` | Passed |
| Frontend startup | `npm run dev` | Vite ready on loopback port 5173 |
| Browser smoke check | In-app browser, actual readiness text, refresh button, rendered layout | Ready displayed; refresh returned ready |
| Browser console | Error/warning log inspection | No recorded errors/warnings |

The container image was built, but a separately running containerized backend was not smoke-tested. The live backend was the packaged JAR. Browser verification was a manual automation smoke check in the available viewport, not a Playwright E2E suite or a full responsive/accessibility audit. Database outage behavior was not fault-tested. JPA has no entities yet, so ddl-auto=validate is configuration, not verification of ORM mappings.

## Integration coverage

Tests verify actual migration execution and readiness, cross-merchant order reference rejection, nonpositive amount rejection, unknown payment blocking a new chargeable attempt, failed-attempt retry capacity, captured-payment uniqueness, and duplicate idempotency reservation rejection. These are foundation checks; no implemented provider debit, journal, refund, settlement or event-processing invariant is claimed.

## Dependency compatibility findings

Initial TypeScript 7.0.2 selection was rejected by typescript-eslint 8.74.0, which supports TypeScript below 6.1. Pinned TypeScript 6.0.3 resolved the conflict. ESLint 9 reported end-of-support; ESLint 10.16.0 and @eslint/js 10.0.1 installed and passed. No peer-dependency bypass or forced installation was used. Registry metadata and successful builds verified the selected dependency set.

Backend report files are generated under payment-core/target/{surefire-reports,failsafe-reports}; they are ignored build outputs. Re-run the documented command to reproduce them. The project has no remote or commit yet, so no Git revision or CI run is asserted.
