# Security and simulation boundary

PaySentinel is a synthetic payment research project. Never submit real card numbers, CVVs, banking credentials, UPI PINs or real customer funds. No certification or production financial guarantee is claimed.

## Implemented and tested in Phase 1

- BCrypt cost 12, bounded passwords and generic login failure responses.
- Opaque access/refresh tokens stored only as hashes, absolute expiry, atomic refresh rotation and durable logout revocation.
- HttpOnly/SameSite Strict cookies; CSRF-protected browser writes with masked tokens. COOKIE_SECURE defaults false only for local HTTP; HTTPS deployments must enable it.
- Merchant ownership checks on every exposed tenant resource and order-scoped checkout capabilities. Public registration assigns only MERCHANT. Nonmerchant role access is denied at the API and hidden in the UI.
- High-entropy hash-stored API keys, one-time display, rotation/revocation and no credential-management access from API keys.
- Atomic database-backed authentication attempt counters for normalized account and direct remote IP.
- Bound SQL parameters, monetary bounds, order locks, chargeable-attempt uniqueness and immutable payment financial identity.
- Append-only payment state history/audit triggers; separate gateway runtime/migration roles, no runtime DDL and no runtime Flyway metadata access.
- Independent provider database and service-token-protected HTTP endpoints; explicit UNKNOWN rather than blind retry.
- Loopback local service bindings, Flyway clean disabled and no automatic data reset. The host-only reliability lab has an allowlisted, bounded scenario launcher; containerized core has no Docker socket and serves reports read-only.

Read [threat model](docs/security/THREAT_MODEL.md) and [verification evidence](docs/verification/PHASE1.md). These are implementation-specific checks, not a complete security assessment.

## Outstanding controls and limits

Later phases implemented ledger posting, refund idempotency, Redis risk limits, encrypted webhook secrets, signing and replay controls, and role-gated merchant/finance/engineering/auditor views. Phase 8 security regression tests cover tenant separation, invalid and revoked keys, expired sessions, CSRF, rate limits and unauthorized lab access. The dependency review is recorded in [Phase 8 verification](docs/verification/PHASE8.md).

**Public deployment remains blocked.** Webhook delivery now validates and pins DNS addresses per attempt, but the public VM still needs host-level outbound firewall policy and validation. Expired session and authentication counter cleanup is implemented; email verification, password reset, provider schema/runtime role separation and HTTPS deployment remain outstanding. The gateway and provider now use Spring Boot 4.2 / Spring Framework 7.1, with 56 passing backend tests; a fresh resolved-graph scan and deployment-specific image/egress checks are still required before public exposure. No arbitrary role-assignment endpoint exists.

The image scan uses a narrowly scoped [Grype exception](.grype.yaml) for CVE-2026-133325 in Tomcat 11.0.29. [Apache's advisory](https://tomcat.apache.org/security-11.html) limits this issue to clustered Tomcat nodes using TLS 1.3 with TLS-PSK; PaySentinel runs standalone embedded Tomcat with no cluster or TLS-PSK configuration. The exception applies only to that CVE and exact package version. Remove it when a fixed Tomcat release is available, and retain the critical-severity gate for every other finding.

Local database/provider service credentials are synthetic development defaults. Redis has no authentication and is auxiliary. The provider role currently owns its schema. The gateway's local provisioning script grants DML defaults for future tables and re-revokes direct ledger DML each run. A compromised app/database host is outside current protections. A privileged DBA can alter/drop triggers; append-only application access is not protection from administrators.

No public hosting is configured. Do not publish the local Compose stack as-is. Keep .env, .tools, merchant-demo/.data and one-time credentials out of version control. Report vulnerabilities privately to the repository owner; add a real reporting channel before public publication.
