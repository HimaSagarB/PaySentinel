# Phase 4 verification — 2026-12-08

All transactions and destinations were synthetic/local. Docker ran PostgreSQL 17.7 for gateway and Provider Alpha, Redis, and Apache Kafka 4.1.1. Gateway V8 migrated the persistent database without resetting earlier financial records. The provider database remained independent.

## Automated checks

`./scripts/mvn.sh -B -ntp verify` passed **12 unit + 33 integration = 45 tests**, with no failures/errors/skips. The isolated Kafka/PostgreSQL suite verified outbox publication, an abandoned claim becoming publishable after lease expiry, duplicate Kafka records producing one processed marker and one webhook delivery, signature correctness, retry after a 503 outage, secret encryption and rejection of a metadata-service destination. The payment/provider integration suite verified a durable recovery job resolving an UNKNOWN payment through the original provider reference, with one capture journal and attempt history. Frontend TypeScript/Vite build and zero-warning ESLint passed; the Node merchant receiver passed syntax checking.

## Live failure experiments

`tests/integration/phase4-smoke.py` ran against the migrated gateway and persistent Kafka. A lost provider response initially left a payment UNKNOWN; the worker rechecked the original provider and captured it with a journal. A signed webhook initially received HTTP 503, retried and was acknowledged. The test then stopped Kafka, captured a second payment, observed its `payment.captured` outbox event still PENDING after the financial commit, restarted Kafka and observed PUBLISHED plus signed webhook delivery. Evidence is in `.tools/phase4-live-smoke.json` (local build artifact).

`tests/integration/phase4-merchant-demo-smoke.py` registered the sample Node merchant endpoint while its receiver was down. Capture committed, delivery entered RETRY_SCHEDULED, the receiver started, and delivery became DELIVERED. SQLite contained one event row; a second correctly signed request with the same event ID returned `duplicate: true` and left the row count at one. Evidence is in `.tools/phase4-merchant-smoke.json` (local build artifact).

With writes quiescent, the [independent two-database checker](phase4-local-check.json) returned PASS for all 17 applicable checks. It covered balanced journals, capture/refund/remittance/settlement/provider evidence, outbox state, consumer markers, webhook tenant and acknowledgment linkage, and bounded recovery records. This checker recomputes from database snapshots rather than calling the gateway's validation routines.

## Limits

- `--quiescent` is an operator assertion; two independent databases have no shared atomic snapshot. The broker and provider cannot participate in one atomic commit with PostgreSQL, so publication and webhook delivery are at least once.
- The live Kafka outage was a broker stop/restart, not a literal gateway process crash or network partition. The abandoned-claim test exercises lease recovery in disposable infrastructure.
- Public webhook egress still needs address-level network enforcement to close the DNS rebinding gap. Local loopback is explicitly enabled only for the isolated development smoke.
- This is functional correctness evidence for bounded workloads, not a throughput, latency or production availability benchmark.
