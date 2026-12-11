# Phase 2 financial correctness

## Capture transaction

The gateway reserves a `payment.create` idempotency key and one logical payment under the order lock before contacting Provider Alpha. The request hash covers order ID, method, and synthetic instrument. Reuse with changed content returns 409. An additional key for the same still-chargeable order/instrument aliases the existing logical payment. Terminal responses are stored in every associated key and replayed exactly. Idempotency records are retained for at least 30 days; no cleanup currently deletes payment keys.

The authorization and capture HTTP calls occur outside database transactions. Provider Alpha enforces unique authorization/capture keys and payment reference in its separate database. If a response is lost, the gateway preserves UNKNOWN and queries the original provider operation. A 404 query for UNKNOWN is not treated as proof of failure. PROCESSING/CAPTURE_PENDING operations have a 30-second dispatch lease; an expired retry queries the original provider before using the same stable operation keys. Manual recheck is available. Background recovery is Phase 4.

On a definitive provider capture, one gateway transaction locks order then payment, checks receipt identity/amount/method/currency/reference, transitions the payment, marks the order PAID, calls `post_payment_capture`, completes attempts and all associated idempotency keys, and commits. The security-definer function inserts or reuses three merchant accounts, builds a draft journal with positive entries, checks equal debits and credits, posts the journal, updates account projections, and inserts `payment.captured` into the durable outbox. Its unique source key is `(PAYMENT_CAPTURE, payment_id)`. This phase stores outbox events; publishing is Phase 4.

Capture amount G and snapshotted fee F produce debit provider receivable G, credit merchant payable G−F and credit platform fee revenue F. Zero-value lines are omitted. Amounts/fees are integer paise. `fee_basis_points` defaults to 200 and is immutable on each payment. A one-paise payment therefore has a zero fee and two positive entries. PostgreSQL `NUMERIC` is used for aggregate projection totals.

## Database controls and evidence

V4 and V5 reject unbalanced/draft posted journals, edits to posted journals and any edits/deletes to ledger entries or accounts. The application role has SELECT on ledger tables and EXECUTE on the controlled capture function, without direct ledger DML. Payment transitions, monotonic versions, contiguous history, fee snapshots, provider reference, PAID order, journal allocation, and matching outbox event are checked at transaction commit for current-book payments. The controlled function is idempotent for an already-posted capture.

Phase 1 payments were migrated with `accounting_version=0`. New payments default to version 1. Historical captures are explicitly excluded from current-book balances and checker pass counts. No backfill is attempted without independently verifiable provider evidence.

The merchant ledger API exposes accounts, exact string-valued paise balances, journals, entries, and a read-only invariant summary. Provider evidence is marked INCONCLUSIVE there because the provider database is independent. `scripts/check-financial-invariants.py` reads repeatable-read snapshots from both databases, recomputes allocations, balances, histories, keys, tenant linkage and provider debit identity without calling gateway validation/posting code. Cross-database snapshots are not atomic; use `--quiescent` only while application/provider writes are paused. Future refund/settlement checks are marked NOT_APPLICABLE.

The order is the first lock for reservation and capture. Account rows are locked in ID order before posting. This bounds common deadlock paths but does not establish a general throughput or availability guarantee. A provider debit can precede the gateway commit; the injected outbox-failure test confirms the gateway bundle rolls back and the original provider receipt can later complete it.
