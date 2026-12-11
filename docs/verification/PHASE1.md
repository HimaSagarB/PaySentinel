# Phase 1 verification — 2026-12-07

Environment: macOS ARM64, Java 21.0.13.1, Maven 3.9.11, Node 24.15.0, Docker Desktop 29.4.1, PostgreSQL 17.7. No benchmark or cloud deployment was performed.

## Backend automated results

`./scripts/mvn.sh -B -ntp verify` passed after Phase 1 migrations and privilege corrections: **12 unit tests + 18 integration tests = 30 total, zero failures/errors/skips**. FoundationIT has five tests and PhaseOneIT has thirteen. Failsafe/Surefire output is generated under payment-core/target and ignored as build output.

PhaseOneIT uses isolated gateway/provider PostgreSQL containers and starts Provider Alpha as a separate HTTP application context on a random port. The gateway runs as paysentinel_app, Flyway as its separate owner. Coverage includes:

- Real CSRF endpoint/cookie/header flow; missing CSRF and anonymous order access rejected.
- Hash-stored access/refresh tokens; HttpOnly/SameSite cookie attributes; access expiry, refresh rotation, old refresh denial and logout.
- API-key metadata does not disclose secrets/hashes; key hashing, rotation/revocation and API-key credential-management denial.
- Tenant A/B isolation for orders, payments, checkout-session creation and key revocation; checkout recheck scope.
- Order creation replay, different-content conflict and monetary validation.
- UPI capture and independently persisted provider debit, PAID order and exact ordered state history; history mutation rejected.
- Card definitive decline with no debit, followed by a separate successful attempt.
- Capture commit followed by unavailable confirmation: gateway UNKNOWN, same attempt retained, different attempt blocked, safe original-provider recheck.
- Eight concurrent checkout requests: one gateway payment ID and one provider debit for the tested order.
- Provider restart against its existing database retains captured records; query without service token rejected.
- Expired checkout token / cancelled order rejection.
- Runtime DDL and Flyway metadata access denied; AUDITOR cannot create orders.
- Failed authentication attempts reach and enforce the account limit.

No test is skipped because Docker is unavailable. No in-memory database substitutes for PostgreSQL.

## Live HTTP path

`python3 tests/integration/phase1-smoke.py` passed against running persistent local gateway/provider services. It registered a synthetic merchant, authenticated using real cookies/CSRF, generated an API key, launched the independent Node merchant server, created a SQLite purchase/order/checkout, completed a provider-backed UPI capture, refreshed the merchant receipt to PAID and read the ordered gateway history.

Observed smoke payment: 2823e76f-9549-4ac8-b281-dc54958a5a8c. Order: b0eb20b9-d2df-4fee-8f17-f82d0c4c9a2a. These are local synthetic evidence identifiers, not throughput measurements. The smoke test starts/stops its own merchant process without resetting data.

## Browser path

The in-app browser verified sign-out and sign-in, order BROWSER-PHASE1-001 for 100000 paise, scoped hosted checkout, the lost-confirmation instrument, UNKNOWN UI with no retry-debit button, original-provider recheck, CAPTURED UI and the merchant's persisted state timeline including UNKNOWN → CAPTURED. Observed payment: 035128ca-9509-47b4-ad54-832b5944027a. Provider reference: 652f9861-d622-4861-a446-435102faa1a7.

Browser testing found and corrected a query-cache clearing bug that detached the active identity observer on login. The sign-out/sign-in sequence was repeated after the fix and succeeded. No recorded console errors/warnings were returned at the end of browser verification. This was a live browser smoke check, not a committed Playwright E2E suite, full responsive audit or accessibility certification.

## Frontend and packaging

Frontend TypeScript check, ESLint with zero warnings and Vite production build passed. React Router 7.18.7, React Hook Form 7.93.0, Zod 4.6.7 and resolvers 7.0.12 installed with exact pins and no peer-dependency bypass. Java code uses pinned Google Java Format 1.28.0; frontend uses Prettier 3.6.2.

Provider Alpha and payment-core Docker image builds passed. Services used in live verification were Java processes, not the containerized application profile. PostgreSQL/Redis/provider DB ran in Compose. The live gateway was restarted with V3 runtime privilege isolation; the live database reported V1/V2/V3 success, runtime migration SELECT=false and history UPDATE=false, and HTTP readiness returned UP. Repeating local role provisioning preserved those restrictions.

## Limits

- No journal, balanced accounting, refund, settlement, financial outbox/event or signed webhook is implemented.
- The eight-request test is not the required Phase 2 1,000-request financial storm and makes no general scaling guarantee.
- Lost confirmation is deterministic HTTP 504 after commit; literal network/process chaos experiments remain pending.
- Automatic recovery/leases are pending. A provider authorization that never reached capture can remain unresolved and safely blocks another debit.
- Provider schema/runtime role separation, auth cleanup, complete threat/security suite, Playwright suite and production deployment remain pending.
- The static OpenAPI JSON describes implemented routes; no Swagger UI or external schema validator run is claimed.
