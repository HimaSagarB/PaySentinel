# Phase 1 — merchant to independent provider

## Boundaries

Identity owns registration, hashed credentials and persistent sessions. Orders own merchant references, money, expiration and durable order-create replay. Checkout owns opaque tokens scoped to one order. Payments own reservations, state/history and provider observations. Provider Alpha is a separate Maven module/application/package/database with its own credentials. Core imports the provider artifact only in test scope; the executable gateway does not depend on provider implementation classes.

The gateway exposes no arbitrary financial state mutation endpoint. Public registration grants only MERCHANT. FINANCE, ENGINEER and AUDITOR role records exist; their future APIs remain denied. The integration suite verifies an AUDITOR cannot create orders. No public role-assignment endpoint exists.

## Authentication

BCrypt cost 12, passwords 12–64 characters and at most 72 UTF-8 bytes. Email is case-normalized. Unknown-account login uses a dummy BCrypt hash. Session access and refresh tokens each use 32 random bytes; only SHA-256 hashes are persisted. Access expires after 30 minutes; refresh has an absolute seven-day deadline. Refresh locks the original session and atomically rotates both tokens, so the previous refresh token cannot be reused. Logout revokes the durable session and clears both cookies. Suspended merchants cannot authenticate.

Cookies are HttpOnly, SameSite=Strict and host-only. COOKIE_SECURE=true is required behind HTTPS; false is explicitly for local HTTP. CSRF uses Spring Security's cookie repository with an HttpOnly cookie; GET /auth/csrf returns the masked token for the request header while the browser sends the expected cookie. BREACH masking remains enabled. Same-origin Vite proxy avoids permissive CORS. The client serializes refresh attempts per tab and never stores auth tokens in localStorage.

Authentication attempts use atomic PostgreSQL UPSERT counters: 10 per normalized account and 100 per direct remote IP in a fixed five-minute window. Both registration and login count; failed authentication cannot roll back counters. Proxy identity and retention cleanup require later deployment/hardening work. No real fraud-detection claim is made.

API keys use ps_test_ plus 32 random bytes. Only hashes and a display prefix persist. Browser sessions with MERCHANT role can issue, rotate and revoke them. API keys have merchant-only API access; they cannot list/manage credentials or call /auth/me. Valid bearer-key requests are CSRF-exempt because authentication is an explicit header; invalid keys do not fall back to browser cookies.

## Order creation and checkout

An atomic idempotency reservation is locked by merchant/scope/key. Canonical JSON sorts map keys, including nested metadata. A replay with identical content returns the stored creation response; changed content returns 409. Creation, response persistence and order audit commit together. Merchant references remain independently unique. Retention is at least 30 days and no purge runs yet.

Checkout tokens are 32 random bytes, hash-stored and expire after 15 minutes or order expiration, whichever is sooner. The URL uses a fragment to keep tokens out of HTTP request URLs and ordinary server logs. Browser requests send X-Checkout-Token; token handlers do not authenticate from cookies. Tokens are bearer capabilities: protect links. A token only grants order-local checkout/payment/recheck access. Cross-merchant and same-order checks are enforced server-side. No real payment instrument input exists.

## Payment sequence

```mermaid
sequenceDiagram
    participant C as Scoped checkout
    participant G as Gateway
    participant D as Gateway PostgreSQL
    participant P as Provider Alpha
    participant PD as Provider PostgreSQL
    C->>G: Pay with predefined synthetic instrument
    G->>D: Lock order; reserve payment and stable operation keys
    D-->>G: Commit PROCESSING and history
    G->>P: Authorize (no gateway transaction held)
    P->>PD: Persist authorization or definitive decline
    P-->>G: Durable receipt
    G->>D: Commit AUTHORIZED and CAPTURE_PENDING with history
    G->>P: Capture (stable capture key)
    P->>PD: Atomically record one customer debit and capture
    P-->>G: Receipt, or HTTP 504 after commit
    G->>D: Commit CAPTURED/PAID or UNKNOWN and history
    G-->>C: Final response or 202 pending
```

READ COMMITTED plus order locks and the partial unique chargeable-payment index prevents overlapping potentially chargeable attempts. Network calls are bounded (2s connection, 5s response) and outside gateway transactions. No generic payment retry or alternate provider failover exists. Incoming receipts must match payment ID, amount, currency, method and previously known provider reference. Stored financial identity is immutable through database triggers. App-level transitions use the explicit Java model, version checks, history and audit in one database transaction. A complete database-enforced transition graph remains Phase 2 work.

Unknown recheck queries the original provider by gateway payment reference, then locks/revalidates the current order/payment. Confirmed CAPTURED/DECLINED observations may resolve it; an unavailable query or merely authorized provider record preserves pending status. Phase 1 has manual recheck, not an automatic recovery scheduler. Process death after authorization but before capture can require future worker/operator intervention; it never frees the order for a blind second debit.

The provider's lost-response instrument commits capture/debit and then returns HTTP 504 instead of its receipt. This is a deterministic backend lost-confirmation scenario, not literal network packet loss. Toxiproxy/process-boundary chaos experiments remain Phase 6. Provider query reads the independently committed record. Tests restart the provider process context and retrieve the same captured record.

## Deliberate Phase 1 boundary

Captured means provider capture confirmed. No balanced journal or financial outbox is posted yet. Payment-scoped durable idempotency, atomic ledger posting, independent journal invariants and the 1,000-request storm belong to Phase 2. Outbox publication, signed webhooks and automatic recovery are Phase 4. Standalone authorize/capture merchant endpoints, profile editing, password reset, webhook configuration, advanced provider controls, full operations role interfaces and Swagger UI are not implemented.

## Runtime privilege and audit

Gateway migrations and runtime use separate PostgreSQL roles locally and in PhaseOneIT. Runtime cannot create/alter tables or read migration history in the local stack. Append-only audit/history triggers reject UPDATE/DELETE even for ordinary application DML. All SQL uses bound parameters. The provider owns a different PostgreSQL service, so gateway credentials have no provider database privileges. Provider HTTP endpoints require a constant-time service-token comparison. The local provider role still owns its schema; tighten it before public deployment. Global default DML grants for future gateway tables must be narrowed as ledger functions are introduced.
