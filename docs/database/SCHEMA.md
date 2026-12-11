# Initial database design

V1__transaction_foundation.sql is the only initial migration. Never edit it after sharing a deployed database; add forward migrations.

| Table | Purpose and constraints |
| --- | --- |
| merchants | Synthetic tenant identity; active/suspended status |
| orders | Merchant-scoped unique reference, INR positive bounded money, expiry and version |
| payments | Composite order/merchant foreign key, state/method checks, version and chargeable-attempt uniqueness |
| payment_attempts | Stable unique provider operation key and persisted external attempt identity |
| payment_state_history | Unique aggregate version, reason and correlation identifier |
| idempotency_records | Unique tenant + scope + key, SHA-256 request hash, durable resource/response/retention |
| outbox_events | Versioned envelope, unique aggregate transition event, retry/lease metadata |

```mermaid
erDiagram
    merchants ||--o{ orders : owns
    merchants ||--o{ payments : owns
    orders ||--o{ payments : attempts
    payments ||--o{ payment_attempts : dispatches
    payments ||--o{ payment_state_history : records
    merchants ||--o{ idempotency_records : scopes
    merchants ||--o{ outbox_events : owns
```

The partial unique index includes CREATED, PROCESSING, AUTHORIZED, CAPTURE_PENDING, UNKNOWN and CAPTURED. FAILED/CANCELLED records are retained while allowing eligible new operations. The composite foreign key prevents a payment from claiming another merchant's order. Amount equality with the order, persisted transition evidence, history insertion and atomic ledger posting still require the forthcoming transactional API and additional database controls.

Indexes serve merchant reverse-chronological payment queries and due outbox work. No invented EXPLAIN measurements exist; query analysis will accompany actual query implementations.

Timestamps are TIMESTAMPTZ. PostgreSQL READ COMMITTED is the initial isolation level. Schema creation uses a local migration owner; runtime/migrator credentials must be separated and direct ledger mutation privileges restricted before ledger APIs exist. Phase 0 has no financial write endpoint.

Identity/session/API-key/checkout tables arrive in Phase 1; accounts/journals/entries/projections and stronger posting controls in Phase 2; refund/settlement/reconciliation records in Phase 3; consumer/recovery/webhook records in Phase 4; routing/risk records in Phase 5; laboratory records in Phase 6. All minimum schema requirements remain in the preserved specification and tracker.

Idempotency policy design: retain completed keys at least 30 days; do not purge unresolved keys. Retention expiry never removes order capture uniqueness or financial operation references. Purge/recovery workers are pending and no expiry process runs now.

## Phase 1 extension

V2__merchant_identity_and_checkout.sql adds users, roles, user_roles, merchant_memberships, auth_sessions, auth_rate_buckets, merchant_api_keys, checkout_sessions and audit_events; payments gain synthetic instrument/provider reference. Identity and checkout secrets are hashed. Append-only history/audit and immutable payment financial identity are database-enforced. Gateway runtime role is distinct from Flyway owner and is tested without DDL privileges. Full financial posting/state controls remain Phase 2.

## Phase 2 extension

V4__controlled_double_entry_capture.sql adds per-merchant immutable ledger accounts, capture journals, positive append-only entries and aggregate projections. It snapshots accounting version, fee basis points and exact fee on new payments. `post_payment_capture` is the only gateway runtime posting path and inserts a matching durable outbox event. V5__financial_state_and_bundle_constraints.sql validates legal state edges, version/history continuity and the captured payment/order/journal/outbox bundle at commit. New payments are accounting version 1. Existing captures are version 0 and excluded from this book; no historical journal is fabricated. See [Phase 2 design](../architecture/PHASE2.md).

Provider Alpha has a separate PostgreSQL service and migration history: provider_transactions and customer_debits. Unique payment reference and stable authorization/capture keys prevent duplicate provider debit effects in tested requests. Gateway credentials cannot authenticate to this provider database.

V3__runtime_migration_isolation.sql revokes runtime migration metadata and history mutation privileges when the independently provisioned paysentinel_app role exists. It covers fresh databases where default DML privileges previously applied to newly created Flyway metadata. The local provisioning script preserves those revocations on repeat runs.
