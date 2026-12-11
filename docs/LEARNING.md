# Learning journal

## Phase 0: what exists and why

A timeout describes what the caller observed, not what the provider committed. UNKNOWN is therefore a real payment state. The Java state machine prevents unknown outcomes from becoming failures without definitive evidence. Later provider queries must supply that evidence; a boolean argument alone is not a secure proof mechanism.

Money is stored in paise: INR 1,000 = 100,000 paise. Binary floating-point cannot exactly represent many decimal values. Money.fee uses integer basis points, explicit floor rounding and checked arithmetic. The configured cap keeps fee multiplication within long bounds; sums outside the modeled range fail rather than wrap.

A unique constraint is decided by the database across all application instances. The partial order index includes UNKNOWN, so an uncertain operation cannot release the order for another potentially chargeable attempt. A composite order/merchant foreign key makes tenant ownership part of referential integrity. Neither constraint replaces authorization checks.

Flyway records ordered SQL migrations with checksums. JPA is configured to validate, not generate or mutate the schema. The migration owner is temporarily used only for the local foundation; a restricted application role is required before financial writes exist.

Liveness answers whether the process is alive; readiness includes whether PostgreSQL can be used. The frontend reports actual readiness and explicit unavailable states. A successful health request proves connectivity, not payment correctness.

Unit tests cover the pure money and transition primitives. Integration tests start real PostgreSQL in Testcontainers and verify migration plus database constraints. These initial tests do not prove idempotent payment processing, ledger balance or recovery because those features do not exist yet.

Next learning topics: secure sessions/API-key hashing, transaction boundaries around network calls, provider-side idempotency and atomic journal posting.

## Phase 1: identity, checkout and independent evidence

A session token is a random bearer secret, not a user ID. We persist its SHA-256 hash so a database dump cannot directly replay it. BCrypt is used for passwords because human passwords need deliberately expensive verification; high-entropy random tokens can use fast cryptographic hashing. Refresh locks and rotates the existing session rather than issuing unlimited sessions from the same refresh secret.

HttpOnly prevents JavaScript reading authentication cookies, but browsers still attach cookies automatically. CSRF protection therefore remains necessary. The frontend obtains a masked CSRF token from a same-origin endpoint and sends it as a header. Service API keys and checkout capabilities use explicit headers and separate authorization scopes.

An order is the business boundary for a single payment. A short transaction locks it before reserving a potentially chargeable payment. Database uniqueness includes UNKNOWN. Once reserved, the transaction commits before network I/O; another caller sees the existing operation rather than taking another debit path. Provider authorize/capture identifiers remain stable for that logical payment.

Independent persistence makes failure observable: Provider Alpha commits its debit and then returns HTTP 504 without the success receipt. The gateway records UNKNOWN; a later query returns the already captured provider record. We verified this with both integration tests and the live browser. A generic HTTP retry through a different provider would risk a duplicate debit.

The independent storefront demonstrates integration: its server owns an API key and SQLite order history, while customer JavaScript receives only a scoped checkout URL. Its Phase 1 status query is not a webhook; durable signed webhook delivery is still future work.

Browser testing found that clearing the entire TanStack Query cache during login detached the active identity observer. Updating that identity query in place while removing other tenant data fixed the blank-page transition. Logout uses the same observer-preserving approach.

Phase 2 implements balanced capture posting, payment-scoped durable idempotency, transaction atomicity, stronger database financial controls and independently checked invariants. A provider-confirmed capture now gains a journal and outbox event in one gateway commit for current-book payments; older Phase 1 captures remain explicitly excluded.

## Phase 2: evidence and atomicity

An idempotency key reserves a logical payment before any provider call. Order-level uniqueness and provider operation keys are separate defenses: the first prevents a second active payment, and the latter prevents a duplicate provider debit if an HTTP response is lost. A completed key returns its stored safe response. A PROCESSING retry can recover after its lease expires; UNKNOWN still needs the original provider evidence.

The capture journal and outbox event commit with payment/order state and all linked idempotency records. An injected outbox insert failure demonstrates that a provider debit may exist while the gateway transaction rolls back; querying the original provider repairs the gateway without a second debit. This is why neither an HTTP timeout nor a single service's database should be treated as final financial truth.

The read-only independent checker recalculates entries, fees, projections, state history and keys from direct database snapshots, then compares provider transactions and debits. The two database snapshots are not globally atomic: a cross-database PASS is meaningful only with writes paused. The merchant API therefore marks provider evidence INCONCLUSIVE rather than presenting a false green status. Next: refund/settlement lifecycle and then automatic recovery/outbox delivery.
