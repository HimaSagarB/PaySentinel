# Phase 2 verification — 2026-12-07

Environment: macOS ARM64, project Java 21.0.13.1, Maven 3.9.11, Node 24.15.0, Docker Desktop 29.4.1 and PostgreSQL 17.7. All instruments, debits and amounts are synthetic.

## Automated tests

`./scripts/mvn.sh -B -ntp verify` passed after formatting: **12 unit + 26 integration = 38 tests**, zero failures/errors/skips. FoundationIT runs five PostgreSQL migration/constraint tests. PhaseOneIT runs 21 end-to-end cases against separate disposable gateway/provider PostgreSQL databases, a restricted gateway role, and Provider Alpha over real HTTP.

Phase 2 cases verify exact ₹1,000 capture allocation (100000 debit provider receivable; 98000 credit merchant payable; 2000 credit fee revenue), journal/outbox identity, tenant-scoped reads, completed-key replay/conflict, expired-reservation alias recovery, denied direct ledger mutation and owner-level posted-row immutability. Edge amounts 1, 99, 101 and 100000000000 paise confirm fee floor and cumulative account projections. A privileged test trigger makes the capture outbox insert fail after the provider debit: the gateway keeps CAPTURE_PENDING with no journal/event, then original-provider recheck posts exactly one journal. A privileged one-paise projection alteration produces an invariant API FAIL and returns to PASS after restoration.

The duplicate-submission case released **1,000 virtual-thread MockMvc requests concurrently** against one checkout token and durable payment key. All returned 200 or 202 and the run observed one gateway payment ID, one provider customer debit, one capture journal, one `payment.captured` event and one payment idempotency record. MockMvc enters the Spring route in process; provider requests still cross HTTP. This is correctness evidence for the tested workload, **not** a socket-level HTTP load test or throughput benchmark. No latency/throughput claim is made.

Frontend TypeScript, zero-warning ESLint and Vite production build passed. The payment-core Docker image build passed. Static OpenAPI JSON parsed and references were checked locally; no external schema validator or generated client was run.

## Persistent local path

Existing Phase 1 database migrated from V3 through V4/V5 without altering the two earlier captures. Both retain `accounting_version=0`, have no fabricated journals and are listed by the checker as excluded. HTTP readiness returned UP. Repeat role provisioning left runtime ledger INSERT/UPDATE denied and capture-function EXECUTE allowed.

`python3 tests/integration/phase1-smoke.py` passed using a real cookie/CSRF login, API key, independent Node merchant with SQLite purchase, hosted checkout, Provider Alpha capture, durable payment-key replay, balanced posted journal, outbox and ledger invariant API. Local evidence: payment `45b7bb73-3b05-4684-82f1-3348165ecd3d`, journal `93536541-3209-4ed7-b9bf-424d59aba0f9`.

The in-app browser created synthetic order BROWSER-PHASE2-001 for 12345 paise, captured payment `15dfd68a-4c40-4d68-b8c7-43e676853c37`, and displayed posted journal `eaa8ea0c-c59e-4610-88f5-0aa55a0fe74a`. Its entries showed 12345 debit provider receivable, 12099 credit merchant payable and 246 credit fee revenue. The merchant ledger displayed the same balances, a balanced journal, PASS for available gateway checks, INCONCLUSIVE for provider debit evidence and NOT_APPLICABLE for future refund/settlement checks. The Phase 1 capture on that merchant was visibly excluded.

With writes quiescent after both live captures, `python3 scripts/check-financial-invariants.py --quiescent --output docs/verification/phase2-local-check.json` returned PASS for journal balance (2), exact allocations (2), state history (2), stored projections (6 accounts), idempotency (2), independent provider debits (2), and tenant linkage (8 rows). A copied snapshot with one altered projection returned FAIL. [Machine-readable report](phase2-local-check.json) contains the observed identifiers and counts.

## Limits

- Cross-database snapshots cannot prove a globally atomic instant; `--quiescent` is an operator assertion that writes are paused. Without it, the checker labels provider evidence INCONCLUSIVE.
- A provider debit may precede the gateway commit. Manual recheck repairs a failed/unknown gateway completion; automated background recovery is Phase 4.
- Phase 1 captures remain unaccounted historical rows. Refunds, remittance, settlement, reversals/compensations and reconciliation are Phase 3. Outbox publication, signed webhooks and consumers are Phase 4.
- No literal process crash/network partition campaign, full E2E suite, generalized scalability benchmark, cloud deployment or complete security audit was performed.
