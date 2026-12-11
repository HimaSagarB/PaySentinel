# PaySentinel interview preparation

Use the [diagrams](architecture/DIAGRAMS.md), [decisions](architecture/DECISIONS.md), [accounting policy](architecture/ACCOUNTING_POLICY.md), [Phase 8 evidence](verification/PHASE8.md) and [measured benchmarks](benchmarks/PHASE8.md) alongside these answers. PaySentinel handles **synthetic** money only. The answers distinguish a tested local guarantee from a production claim.

## Product and correctness

1. **What is PaySentinel?** A simulated payment infrastructure with merchant checkout, three independent providers, a double-entry ledger, recovery, reconciliation and fault experiments.
2. **Why this problem?** A successful provider debit and a successful gateway response are different events. The system explores how to preserve a correct financial record when they diverge.
3. **How is it different from a gateway integration?** It implements the gateway-side state, idempotency, ledger, provider simulator and operations workflows instead of only calling an existing gateway SDK.
4. **Why is financial correctness difficult?** Requests repeat, messages disappear, processes fail between writes and providers cannot join one gateway database transaction. Every money movement needs an identifiable, durable outcome.
5. **Provider debit but response lost?** The payment becomes `UNKNOWN`; recovery queries the original provider's durable record with the stable operation key, then posts capture once if confirmed.
6. **Why not blindly retry?** A new operation key can cause a second debit. Even a stable-key retry depends on the provider's idempotency contract; PaySentinel prefers evidence lookup for uncertain outcomes.
7. **How does idempotency work?** Merchant-scoped keys and request fingerprints are persisted; the gateway locks/reserves the logical payment and replays the committed result. Conflicting reuse is rejected.
8. **Why is Redis alone insufficient?** A cache can expire or be lost independently of the money record. PostgreSQL holds durable keys and uniqueness constraints; Redis is used for auxiliary velocity limits.
9. **Two simultaneous requests?** They contend on order/payment rows and database uniqueness. One chargeable logical operation wins; the other observes or replays its result.
10. **Prevent duplicate capture?** Stable provider operation identity, gateway uniqueness, transactional capture posting and independent provider debit uniqueness. The 1,000-request test observed one debit and journal in its run.
11. **Double-entry ledger?** Every journal has opposing entries whose signed amounts sum to zero. Capture, refund, remittance and payout each have explicit accounting movements.
12. **Why not one mutable balance?** A balance alone cannot reconstruct cause or detect missing/duplicated movements. Immutable journals support audit and independent recomputation.
13. **How are journals balanced?** Typed posting functions and deferred database checks constrain entries and projected balances in the same transaction.
14. **ACID in this project?** Gateway transactions atomically commit local state/journal/outbox, isolate competing reservations with row locks and persist in PostgreSQL. ACID does not extend across the provider API.
15. **Isolation level?** PostgreSQL's default `READ COMMITTED` plus explicit row locks and uniqueness checks for critical capacity and state transitions; no serializable cross-service transaction is claimed.
16. **How do row locks work?** Concurrent writers to the same order/merchant capacity wait for the current short transaction, then re-evaluate the latest committed state.
17. **Deadlocks?** Keep transactions short, lock shared resources in a consistent order, and call providers outside locks. A deadlock can still occur; PostgreSQL aborts a victim and the caller must retry safely.
18. **Excessive refunds?** Reserve refundable capacity under merchant/payment locks, check cumulative successful and reserved amounts, and post success or release journals.

## Events, recovery and external systems

19. **Dual-write problem?** Committing a payment then separately publishing Kafka can leave one without the other after a crash.
20. **Outbox solution?** Capture state, journal and an outbox row commit together; a worker later leases and publishes the row. Publication can repeat, so consumers deduplicate.
21. **Why Kafka?** It demonstrates durable asynchronous event distribution and consumer recovery. A simpler queue could suit a smaller production system.
22. **Can Kafka duplicate?** Yes. Publication/rebalance/retry can deliver an event more than once; PaySentinel records processed event IDs.
23. **At least once?** The system retries until acknowledgment or dead-letter, so duplicates are possible. It does not promise every external merchant will process an event.
24. **Why difficult exactly once externally?** Kafka, the gateway DB and an arbitrary merchant HTTP endpoint cannot share one transaction. The receiver uses event-ID deduplication.
25. **Idempotent consumer?** Insert a unique processed-event marker and create webhook work transactionally; repeated Kafka delivery sees the marker.
26. **Signed webhooks?** The gateway HMAC-signs an event envelope using an endpoint secret; the sample receiver verifies it in constant time and deduplicates IDs in SQLite.
27. **Merchant endpoint unavailable?** Delivery attempts record failure and retry with backoff/Retry-After; persistent failure reaches a dead letter that an authorized operator can inspect/replay.
28. **Circuit breaker?** It limits calls to a failing provider and probes recovery. It does not reinterpret an already UNKNOWN payment as safe to route elsewhere.
29. **Provider routing?** Static, round-robin or health-aware rules select a provider for a new eligible operation and persist an explanation. Uncertain operations remain pinned to their original provider.
30. **Recover UNKNOWN?** Durable recovery jobs lease work, query the original provider, and perform a guarded state/journal transition only with definitive evidence.
31. **Reconciliation?** Import/fetch provider reports, compare them with gateway payment/refund/remittance/payout records, classify discrepancies and audit investigation decisions.
32. **Settlement versus capture?** Capture records customer debit and merchant obligation; settlement pays the merchant from funded provider remittance. They are separate journal events.
33. **Financial invariant?** A condition such as balanced journals, at most one capture allocation, bounded refunds or matching provider evidence.
34. **How verify?** Database constraints, 54 backend tests, seeded property cases, 17 isolated fault runs and a quiescent independent checker across gateway/provider DBs. A cross-database snapshot is not atomic.
35. **Chaos versus load?** The lab injects specific failure timings and checks correctness; k6 measures bounded request rates and latency. Neither alone proves the other property.
36. **Reproduce failure?** Seeded lab scenarios stop/delay providers, Kafka or callbacks at selected boundaries, then preserve reports and checker results.

## Performance, operations and limits

37. **p99 latency?** 99% of measured requests finished at or below that duration in the sample. The 10-second local run does not establish a production p99 SLO.
38. **Observed bottleneck?** Unique-payment throughput fell from 204.26 to 85.92 iterations/s from 10 to 50 clients; request p95 rose from 50.69 to 166.13 ms. CPU and pool snapshots did not identify the cause; profile provider, DB locks and workers next.
39. **How scale?** First profile and reduce contention; separate workers and reads, add replicas with safe leases, partition hot data, and use managed durable stores. Preserve idempotency/ledger invariants under each change.
40. **Why avoid more microservices?** The gateway owns one transactional financial boundary. Providers are separate where the network failure boundary matters; splitting ledger/payment state would add distributed consistency costs.
41. **Security threats?** Tenant data leakage, credential theft, CSRF, replay, forged webhooks, SSRF/DNS rebinding and privilege misuse. Application-level DNS pinning is in place; public deployment still needs host egress controls, fresh scans and cloud validation.
42. **Redis failure?** Risk velocity handling follows the configured outage policy; core payment/ledger idempotency remains in PostgreSQL. The policy choice must be documented for any production deployment.
43. **Kafka failure?** Outbox rows stay durable and retry after recovery; financial capture does not depend on immediate publication. Webhook delivery is delayed.
44. **PostgreSQL failure?** Gateway financial operations stop or fail safely; workers resume from durable records after recovery. There is no single-instance high-availability claim.
45. **What did not work?** The first combined duplicate benchmark had 10 client timeouts despite a passing HTTP failure threshold. The raw run was retained and an isolated repeat separated interference from the duplicate path; the exact cause remains unproven.
46. **What improve?** Resolve Spring advisories and webhook egress, add verified backups/cloud deployment, provider least privilege, retention cleanup, broader browser/role tests and longer performance profiling.
47. **What is simulated?** Money, UPI/cards, providers, remittance and merchant payouts. The databases and network/process failure modes are real local infrastructure.
48. **Actual guarantees?** In tested local scenarios, guarded transactions and independent checks show single logical capture and balanced journals. There is no certified real-money, public uptime or cross-database atomicity guarantee.
49. **Before real money?** Regulatory/legal review, certified integrations, supported security patches, external audit, hardened networking/secrets, operational SLOs, backup/restore drills, incident response and much broader testing.
50. **Main learning?** A timeout is missing information, not a failed debit. Preserve uncertainty and require evidence before changing the financial record.

## Resume claim with measured evidence

“Built a synthetic payment platform with durable idempotency, double-entry accounting and original-provider recovery; verified 54 backend tests and 17 isolated failure scenarios, including a 1,000-request duplicate-submission correctness run with one provider debit and capture journal. Measured local k6 throughput/latency across four bounded workloads.” Link the [test record](verification/PHASE8.md), [lab report](verification/PHASE6.md) and [benchmark data](benchmarks/PHASE8.md). Do not describe the local run as production throughput or the proposed cloud plan as deployed.
